package forge.web.quest;

import forge.LobbyPlayer;
import forge.deck.Deck;
import forge.deck.DeckGroup;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.GameView;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.limited.BoosterDraft;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.QuestDraftUtils;
import forge.gamemodes.quest.QuestEventDraft;
import forge.gamemodes.quest.QuestEventDraft.QuestDraftFormat;
import forge.gamemodes.quest.data.QuestAchievements;
import forge.gui.GuiBase;
import forge.item.BoosterPack;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.player.GamePlayerUtil;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.MyRandom;
import forge.util.TextTranslation;
import forge.util.storage.IStorage;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.Playing;
import forge.web.WebSession.QuestPage;
import forge.web.WebSession.Stage;
import forge.web.deck.DeckWorkspace;
import forge.web.images.SkinSprites;
import forge.web.limited.OfflineDraft;
import forge.web.match.NetplaySeat;
import forge.web.match.WebGuiGame;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.FromBrowser.QuestDraftEnter;
import forge.web.protocol.FromBrowser.QuestDraftLeave;
import forge.web.protocol.FromBrowser.QuestDraftToken;
import forge.web.protocol.ToBrowser.DraftState;
import forge.web.protocol.ToBrowser.QuestBracketSlot;
import forge.web.protocol.ToBrowser.QuestDraftMode;
import forge.web.protocol.ToBrowser.QuestDraftPrizes;
import forge.web.protocol.ToBrowser.QuestDraftRow;
import forge.web.protocol.ToBrowser.QuestDrafts;
import forge.web.protocol.ToBrowser.QuestReward;
import forge.web.protocol.ToBrowser.QuestTournament;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The current quest's draft tournaments (Forja-Mágica): desktop's Tournaments screen, drawn on the Quest page. A tournament is
 * entered for a fee, drafted against seven computer players, and played as three rounds of matches. The matches between two
 * computer players get desktop's simulated result, as on desktop with that option on and in the mobile app.
 */
final class QuestTournaments implements IHasForgeLog {
    /** The quests' lock, see WebQuest. */
    private static final Object QUESTS = QuestDecks.LOCK;
    /** A bracket has eight players and seven matches, so this many results end any tournament. */
    private static final int MOST_RESULTS = 7;

    private final WebQuest owner;
    private final WebSession session;
    private final WebGuiBase ui;
    private final DeckWorkspace decks;
    private final NetplaySeat local;
    /** The entered tournament's draft while its packs are being picked, or null. */
    private volatile OfflineDraft draft;
    /** The tournament match being played, or null. Written under the quests' lock, and read under it except by leaving(). */
    private volatile Bout playing;
    /** The next match is being opened. The session tells the browser its stage before the match exists. */
    private volatile boolean opening;

    QuestTournaments(final WebQuest owner, final WebSession session, final WebGuiBase ui, final DeckWorkspace decks, final NetplaySeat local) {
        this.owner = owner;
        this.session = session;
        this.ui = ui;
        this.decks = decks;
        this.local = local;
    }

    /** A match of the tournament. opponent is the computer player's name in the bracket. */
    private static final class Bout {
        private final HostedMatch match;
        private final String opponent;
        private final LobbyPlayer me;
        /** The player walked out of a match that was not over, which gives the match to the opponent. */
        private volatile boolean forfeit;
        /** The match's result is in the bracket. */
        private volatile boolean recorded;

        Bout(final HostedMatch match, final String opponent, final LobbyPlayer me) {
            this.match = match;
            this.opponent = opponent;
            this.me = me;
        }
    }

    private static String text(final String key, final Object... args) {
        return Localizer.getInstance().getMessage(key, args);
    }

    private boolean onPage() {
        return session.hosting() && session.stage() instanceof QuestPage;
    }

    /** The draft being picked, for the session to route picks to and to send again to a browser that reconnects. */
    OfflineDraft draft() {
        return draft;
    }

    /** A tournament match is being played, or is being opened and has not reached its table yet. */
    boolean inMatch() {
        return playing != null || opening;
    }

    private static boolean open(final QuestController quest) {
        return quest.getAssets() != null && quest.getName() != null && quest.getAchievements() != null;
    }

    /** Runs a change to the tournaments under the quests' lock, off the socket's thread. What it throws is told to the player. */
    private void later(final String name, final Runnable change) {
        ui.runBackgroundTask(name, () -> {
            synchronized (QUESTS) {
                try {
                    change.run();
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Quest tournament failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** Sends the tournaments. */
    void send(final BrowserChannel channel) {
        if (!onPage()) {
            return;
        }
        later("Quest tournaments", () -> channel.send(page(null)));
    }

    /** Which of desktop's Tournaments screens the quest is at. */
    private static QuestDraftMode mode(final QuestController quest) {
        final QuestAchievements achievements = quest.getAchievements();
        if (achievements.getDraftEvents() == null || achievements.getDraftEvents().isEmpty()) {
            return QuestDraftMode.none;
        }
        final IStorage<DeckGroup> drafted = quest.getDraftDecks();
        if (drafted == null || !drafted.contains(QuestEventDraft.DECK_NAME) || achievements.getCurrentDraftIndex() == -1
                || achievements.getCurrentDraft() == null) {
            return QuestDraftMode.select;
        }
        return achievements.getCurrentDraft().isStarted() ? QuestDraftMode.active : QuestDraftMode.deck;
    }

    /** The first place of the bracket that has no player yet, or -1 when the tournament is over. */
    private static int nextPlace(final QuestEventDraft current) {
        return Arrays.asList(current.getStandings()).indexOf(QuestEventDraft.UNDETERMINED);
    }

    /** Gives the matches between two computer players desktop's simulated result, up to the player's own next match. */
    private static void advance(final QuestEventDraft current) {
        int results = 0;
        while (nextPlace(current) != -1 && results++ < MOST_RESULTS && QuestDraftUtils.injectRandomMatchOutcome(false)) {
            // Each call decides one match and saves the quest
        }
    }

    /** The tournaments as the page shows them. Called under the quests' lock. */
    private QuestDrafts page(final QuestDraftPrizes prizes) {
        final QuestController quest = FModel.getQuest();
        if (!open(quest)) {
            return new QuestDrafts(QuestDraftMode.none, 0, 0, List.of(0, 0, 0, 0), List.of(), List.of(), null, prizes);
        }
        final QuestAchievements achievements = quest.getAchievements();
        // As desktop's screen does whenever it is shown: a tournament too old leaves, and the ones the wins earned arrive
        achievements.generateDrafts();
        final QuestDraftMode mode = mode(quest);
        final List<QuestDraftRow> events = new ArrayList<>();
        if (mode == QuestDraftMode.select) {
            for (final QuestEventDraft event : achievements.getDraftEvents()) {
                final List<String> boosters = new ArrayList<>();
                for (final String set : event.getBoosterConfiguration()) {
                    boosters.add(FModel.getMagicDb().getEditions().get(set) == null ? set : FModel.getMagicDb().getEditions().get(set).getName());
                }
                events.add(new QuestDraftRow(event.getTitle(), boosters, event.getEntryFee(), event.getAge()));
            }
        }
        final List<String> formats = new ArrayList<>();
        // A token buys a tournament also when none is on offer, as desktop's button does
        if ((mode == QuestDraftMode.select || mode == QuestDraftMode.none) && achievements.getDraftTokens() > 0) {
            for (final QuestDraftFormat format : QuestEventDraft.getAvailableFormats(quest)) {
                formats.add(format.toString());
            }
        }
        QuestTournament current = null;
        if (mode == QuestDraftMode.deck || mode == QuestDraftMode.active) {
            final QuestEventDraft event = achievements.getCurrentDraft();
            if (mode == QuestDraftMode.active && playing == null) {
                advance(event);
            }
            current = tournament(quest, event);
        }
        return new QuestDrafts(mode, quest.getAssets().getCredits(), achievements.getDraftTokens(),
                List.of(achievements.getWinsForPlace(1), achievements.getWinsForPlace(2), achievements.getWinsForPlace(3), achievements.getWinsForPlace(4)),
                events, formats, current, prizes);
    }

    private QuestTournament tournament(final QuestController quest, final QuestEventDraft event) {
        final String[] standings = event.getStandings();
        final List<QuestBracketSlot> bracket = new ArrayList<>();
        for (final String who : standings) {
            bracket.add(QuestEventDraft.UNDETERMINED.equals(who) ? new QuestBracketSlot(null, false, 0)
                    : QuestEventDraft.HUMAN.equals(who) ? new QuestBracketSlot(session.playerName(), true, session.avatarIndex())
                    : new QuestBracketSlot(event.getAINames()[computer(who)], false, event.getAIIcons()[computer(who)]));
        }
        final String rival = event.isStarted() ? rival(event) : null;
        final Deck deck = quest.getDraftDecks().get(QuestEventDraft.DECK_NAME).getHumanDeck();
        return new QuestTournament(event.getTitle(), event.isStarted(), bracket, event.playerHasMatchesLeft(), event.getPlayerPlacement(),
                deck.getMain().countAll(), deckProblem(deck), rival == null ? null : event.getAINames()[computer(rival)]);
    }

    /** A computer player's index in the tournament's names, icons and decks. The bracket numbers them from 1. */
    private static int computer(final String place) {
        return Integer.parseInt(place) - 1;
    }

    /** The computer player the next match pairs the player with, as the bracket names it, or null when that match is not the player's. */
    private static String rival(final QuestEventDraft event) {
        final int place = nextPlace(event);
        if (place < 8) {
            return null;
        }
        final String first = event.getStandings()[(place - 8) * 2];
        final String second = event.getStandings()[(place - 8) * 2 + 1];
        return QuestEventDraft.HUMAN.equals(first) ? second : QuestEventDraft.HUMAN.equals(second) ? first : null;
    }

    /** Why the tournament deck cannot be played, or null. Desktop checks it when the tournament starts and before each match. */
    private static String deckProblem(final Deck deck) {
        return FModel.getPreferences().getPrefBoolean(FPref.ENFORCE_DECK_LEGALITY)
                ? TextTranslation.translate(GameType.QuestDraft.getDeckFormat().getDeckConformanceProblem(deck)) : null;
    }

    /** Pays a tournament's fee and starts its draft, as desktop's "Start Draft" does. */
    void enter(final BrowserChannel channel, final QuestDraftEnter ask) {
        if (!onPage()) {
            return;
        }
        later("Quest tournament", () -> {
            final QuestController quest = FModel.getQuest();
            if (!open(quest) || draft != null || playing != null) {
                return;
            }
            final List<QuestEventDraft> events = quest.getAchievements().getDraftEvents();
            final QuestEventDraft event = mode(quest) == QuestDraftMode.select && ask.index() >= 0 && ask.index() < events.size()
                    ? events.get(ask.index()) : null;
            if (event == null || event.getEntryFee() != ask.fee()) {
                session.tell(WebSession.error(text("lblWebQuestDraftStale")));
                channel.send(page(null));
                return;
            }
            if (event.getEntryFee() > quest.getAssets().getCredits()) {
                session.tell(WebSession.error(text("lblWebQuestShopTooDear", String.valueOf(event.getEntryFee() - quest.getAssets().getCredits()))));
                channel.send(page(null));
                return;
            }
            faces(event);
            final BoosterDraft made;
            try {
                // Desktop's entry: the tournament becomes the quest's current one, the fee is paid and the packs are dealt
                made = event.enter();
            } catch (final RuntimeException ex) {
                refund(quest);
                throw ex;
            }
            draft = new OfflineDraft(() -> made, event.getTitle(), session.playerName(), this::drafted, this::draftFailed);
            session.tell(session.hello());
        });
    }

    /**
     * Gives the tournament's computer players a face each. Desktop draws them when the tournament is made, from the number of
     * avatars its skin has. The web GUI answers that question with none, so here they would all get the first avatar.
     */
    private void faces(final QuestEventDraft event) {
        final int[] icons = event.getAIIcons();
        final int avatars = SkinSprites.avatarCount();
        if (icons == null || avatars <= icons.length || Arrays.stream(icons).distinct().count() > 1) {
            return;
        }
        final List<Integer> free = new ArrayList<>();
        for (int i = 0; i < avatars; i++) {
            if (i != session.avatarIndex()) {
                free.add(i);
            }
        }
        Collections.shuffle(free, MyRandom.getRandom());
        final int[] drawn = new int[icons.length];
        for (int i = 0; i < drawn.length; i++) {
            drawn[i] = free.get(i);
        }
        event.setAIIcons(drawn);
    }

    /** Desktop's cancelled draft: the fee comes back and the tournament is gone. */
    private static void refund(final QuestController quest) {
        final QuestEventDraft current = quest.getAchievements().getCurrentDraft();
        if (current != null) {
            quest.getAssets().addCredits(current.getEntryFee());
            quest.getAchievements().deleteDraft(current);
            quest.save();
        }
    }

    /** A step of the draft, on the draft's thread. The last one ends the draft. */
    private void drafted(final DraftState state) {
        session.tell(state);
        if (state.done()) {
            finish();
        }
    }

    private void draftFailed(final String problem) {
        stop();
        session.tell(WebSession.error(problem));
    }

    /** Leaves the draft before its last pick, as desktop's "Leave Draft" does. */
    void cancel() {
        if (session.hosting()) {
            ui.runBackgroundTask("Quest tournament", this::stop);
        }
    }

    private void stop() {
        final OfflineDraft ended;
        final QuestDrafts page;
        synchronized (QUESTS) {
            ended = draft;
            if (ended == null) {
                return;
            }
            draft = null;
            refund(FModel.getQuest());
            page = page(null);
        }
        ended.close();
        session.tell(session.hello());
        session.tell(page);
    }

    /**
     * The last card is picked. As on desktop, the picks and the computer players' decks are kept in the quest at once, and the
     * deck editor opens. It runs off the draft's own thread, because closing the draft interrupts that thread.
     */
    private void finish() {
        final OfflineDraft done = draft;
        if (done == null) {
            return;
        }
        done.save(QuestEventDraft.DECK_NAME).whenCompleteAsync((group, ex) -> {
            Deck mine = null;
            IStorage<DeckGroup> kept = null;
            final QuestDrafts page;
            synchronized (QUESTS) {
                if (draft != done) {
                    return;
                }
                draft = null;
                if (ex != null || group == null) {
                    netLog.error(ex, "Could not keep the quest draft");
                    refund(FModel.getQuest());
                    session.tell(WebSession.error(text("lblWebSessionDraftSaveFailed", String.valueOf(ex == null ? null : ex.getMessage()))));
                } else {
                    QuestDraftUtils.completeDraft(group);
                    mine = group.getHumanDeck();
                    kept = FModel.getQuest().getDraftDecks();
                }
                page = page(null);
            }
            done.close();
            session.tell(session.hello());
            session.tell(page);
            if (mine != null) {
                decks.openPool(mine, saving(kept), GameType.QuestDraft, session.browser());
            }
        }, r -> ui.runBackgroundTask("Draft", r));
    }

    /**
     * The quest's drafted decks as the deck editor saves into them. They live in the quest's save, so a saved deck saves the
     * quest too, as desktop's tournament deck editor does. The editor calls this while it holds the decks' lock, so nothing
     * here may take that lock while holding the quests' one.
     */
    @SuppressWarnings("unchecked")
    private static IStorage<DeckGroup> saving(final IStorage<DeckGroup> real) {
        return (IStorage<DeckGroup>) Proxy.newProxyInstance(IStorage.class.getClassLoader(), new Class<?>[] {IStorage.class}, (proxy, method, args) -> {
            synchronized (QUESTS) {
                final Object result;
                try {
                    result = method.invoke(real, args);
                } catch (final InvocationTargetException ex) {
                    throw ex.getCause();
                }
                if ("add".equals(method.getName()) && FModel.getQuest().getAssets() != null && FModel.getQuest().getDraftDecks() == real) {
                    FModel.getQuest().save();
                }
                return result;
            }
        });
    }

    /** Opens the tournament deck in the editor. Desktop lets it be changed before the tournament and between its matches. */
    void editDeck(final BrowserChannel channel) {
        if (!onPage()) {
            return;
        }
        ui.runBackgroundTask("Quest tournament", () -> {
            final Deck mine;
            final IStorage<DeckGroup> kept;
            synchronized (QUESTS) {
                final QuestController quest = FModel.getQuest();
                if (!open(quest) || draft != null || playing != null) {
                    return;
                }
                final QuestDraftMode mode = mode(quest);
                if (mode != QuestDraftMode.deck && mode != QuestDraftMode.active) {
                    return;
                }
                kept = quest.getDraftDecks();
                mine = kept.get(QuestEventDraft.DECK_NAME).getHumanDeck();
            }
            // Outside the lock: the editor takes its own lock first and the quests' lock second, on every save
            decks.openPool(mine, saving(kept), GameType.QuestDraft, channel);
        });
    }

    /** Starts the tournament with the deck as it is, as desktop's "Start Tournament" does. */
    void begin(final BrowserChannel channel) {
        if (!onPage()) {
            return;
        }
        later("Quest tournament", () -> {
            final QuestController quest = FModel.getQuest();
            if (!open(quest) || draft != null || playing != null) {
                return;
            }
            if (mode(quest) == QuestDraftMode.deck) {
                final String problem = deckProblem(quest.getDraftDecks().get(QuestEventDraft.DECK_NAME).getHumanDeck());
                if (problem != null) {
                    session.tell(WebSession.error(text("lblWebSessionYourDeck", problem)));
                } else {
                    quest.getAchievements().getCurrentDraft().start();
                }
            }
            channel.send(page(null));
        });
    }

    /** Spends a draft token on a tournament of the format asked for, as desktop's "Spend Token" does. */
    void spendToken(final BrowserChannel channel, final QuestDraftToken ask) {
        if (!onPage()) {
            return;
        }
        later("Quest tournament", () -> {
            final QuestController quest = FModel.getQuest();
            if (!open(quest) || draft != null || playing != null) {
                return;
            }
            QuestDraftFormat wanted = null;
            final QuestDraftMode mode = mode(quest);
            if ((mode == QuestDraftMode.select || mode == QuestDraftMode.none) && quest.getAchievements().getDraftTokens() > 0 && ask.format() != null) {
                for (final QuestDraftFormat format : QuestEventDraft.getAvailableFormats(quest)) {
                    if (format.toString().equals(ask.format())) {
                        wanted = format;
                    }
                }
            }
            // Desktop makes the tournament once to see that the format can hold one, before the token is spent
            if (wanted == null || QuestEventDraft.getDraftOrNull(quest, wanted) == null) {
                session.tell(WebSession.error(text("lblWebQuestDraftStale")));
            } else {
                quest.getAchievements().spendDraftToken(wanted);
            }
            channel.send(page(null));
        });
    }

    /** Desktop's rules for a tournament match: best of three, with no ante. */
    private static GameRules rules() {
        final GameRules rules = new GameRules(GameType.QuestDraft);
        rules.setPlayForAnte(false);
        rules.setMatchAnteRarity(false);
        rules.setGamesPerMatch(3);
        rules.setManaBurn(FModel.getPreferences().getPrefBoolean(FPref.LEGACY_MANABURN));
        rules.setOrderCombatants(FModel.getPreferences().getPrefBoolean(FPref.LEGACY_ORDER_COMBATANTS));
        rules.setUseGrayText(FModel.getPreferences().getPrefBoolean(FPref.UI_GRAY_INACTIVE_TEXT));
        return rules;
    }

    /** Starts the player's next match of the tournament on the browser's own table. Like every match, it starts on the host UI thread. */
    void next() {
        final Stage from = session.stage();
        if (!session.hosting() || !(from instanceof QuestPage page)) {
            return;
        }
        final Deck mine;
        final Deck theirs;
        final String opponent;
        final int icon;
        synchronized (QUESTS) {
            final QuestController quest = FModel.getQuest();
            if (!open(quest) || draft != null || playing != null || mode(quest) != QuestDraftMode.active) {
                return;
            }
            final QuestEventDraft current = quest.getAchievements().getCurrentDraft();
            advance(current);
            final String rival = rival(current);
            final DeckGroup group = quest.getDraftDecks().get(QuestEventDraft.DECK_NAME);
            final String problem = rival == null ? null : deckProblem(group.getHumanDeck());
            if (rival == null || problem != null) {
                if (problem != null) {
                    session.tell(WebSession.error(text("lblWebSessionYourDeck", problem)));
                }
                session.tell(page(null));
                return;
            }
            mine = group.getHumanDeck();
            theirs = group.getAiDecks().get(computer(rival));
            opponent = current.getAINames()[computer(rival)];
            icon = current.getAIIcons()[computer(rival)];
        }
        final Playing stage = new Playing(new WebGuiGame(session.settings()), false, false, page);
        opening = true;
        if (!session.move(from, stage)) {
            opening = false;
            stage.gui().close();
            return;
        }
        session.attach(stage.gui());
        try {
            final ServerGameLobby table = local.openAlone(session.playerName(), stage.gui());
            table.setLimitedType(GameType.QuestDraft);
            final int seat = local.webSeat();
            final LobbyPlayer me = GamePlayerUtil.getGuiPlayer(session.playerName(), session.avatarIndex(), NetplaySeat.storedIndex(FPref.UI_SLEEVES, 0), false);
            final RegisteredPlayer human = new RegisteredPlayer(mine).setPlayer(me);
            final List<RegisteredPlayer> players = new ArrayList<>();
            players.add(human);
            players.add(new RegisteredPlayer(theirs).setPlayer(GamePlayerUtil.createAiPlayer(opponent, icon)));
            ui.playSolo(new WebGuiBase.SoloTable(() -> local.server().getGui(seat), (match, rules, seated, who, begin) -> {
                final Bout bout = new Bout(match, opponent, me);
                synchronized (QUESTS) {
                    playing = bout;
                }
                match.setEndGameHook(() -> gameEnded(bout));
                begin.run();
                table.adopt(match, Map.of(who, table.getSlot(seat)));
            }));
            GuiBase.getInterface().hostMatch().startMatch(rules(), null, players, human, GuiBase.getInterface().getNewGuiGame());
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not start the tournament match");
            synchronized (QUESTS) {
                playing = null;
            }
            local.endMatch();
            session.move(stage, page);
            session.tell(WebSession.error(text("lblWebSessionMatchFailed", String.valueOf(ex.getMessage()))));
        } finally {
            opening = false;
            ui.playSolo(null);
        }
    }

    /** A game of the match ended. Once the match is over, its winner moves on in the bracket, as desktop's result screen does it. */
    private void gameEnded(final Bout bout) {
        final GameView game = bout.match.getGameView();
        // A game that ends because the player walked out is no result. The walkout gives the match to the opponent
        if (game == null || bout.forfeit || !game.isMatchOver()) {
            return;
        }
        synchronized (QUESTS) {
            if (playing == bout && !bout.recorded) {
                record(bout, game.isMatchWonBy(bout.me));
            }
        }
    }

    private static void record(final Bout bout, final boolean won) {
        final QuestController quest = FModel.getQuest();
        final QuestEventDraft current = quest.getAchievements() == null ? null : quest.getAchievements().getCurrentDraft();
        if (current != null && rival(current) != null) {
            // The bracket knows the computer players by name, and takes any other name for the player
            current.setWinner(won ? QuestEventDraft.HUMAN : bout.opponent);
            quest.save();
        }
        bout.recorded = true;
    }

    /**
     * The player is about to leave the tournament's match. Called before the match is ended, because ending a game in progress
     * names a winner. It takes no lock. False when no tournament match is being played.
     */
    boolean leaving() {
        final Bout bout = playing;
        if (bout == null) {
            return false;
        }
        final GameView game = bout.match.getGameView();
        if (game != null && !game.isMatchOver() && !bout.recorded) {
            bout.forfeit = true;
        }
        return true;
    }

    /**
     * The player left the tournament's match. A match that was not over goes to the opponent, as desktop's "Forfeit Tournament"
     * does. The pages are sent in the same step, so that they show the result. channel is null when no browser is there.
     */
    void leftMatch(final BrowserChannel channel) {
        later("Quest tournament", () -> {
            final Bout bout = playing;
            if (bout != null) {
                final GameView game = bout.match.getGameView();
                if (!bout.recorded && bout.forfeit) {
                    record(bout, false);
                    QuestDraftUtils.cancelFurtherMatches();
                } else if (!bout.recorded && game != null && game.isMatchOver()) {
                    record(bout, game.isMatchWonBy(bout.me));
                }
                playing = null;
            }
            if (channel != null) {
                channel.send(owner.page(false));
                channel.send(page(null));
            }
        });
    }

    private static List<String> names(final List<PaperCard> cards) {
        final List<String> names = new ArrayList<>();
        for (final PaperCard card : cards) {
            names.add(card.getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /**
     * Leaves the tournament, as desktop's "Leave Tournament" and "Collect Prizes" do: the prizes of the place reached are paid,
     * the drafted cards join the quest's cards, and the deck joins its decks. The page has asked the player to confirm.
     */
    void leave(final BrowserChannel channel, final QuestDraftLeave ask) {
        if (!onPage()) {
            return;
        }
        later("Quest tournament", () -> {
            final QuestController quest = FModel.getQuest();
            if (!open(quest) || draft != null || playing != null) {
                return;
            }
            final QuestDraftMode mode = mode(quest);
            if (mode != QuestDraftMode.deck && mode != QuestDraftMode.active) {
                channel.send(page(null));
                return;
            }
            final QuestEventDraft current = quest.getAchievements().getCurrentDraft();
            final List<QuestReward> rewards = new ArrayList<>();
            int place = 0;
            if (current.isStarted()) {
                place = current.getPlayerPlacement();
                final QuestEventDraft.QuestDraftPrizes prizes = current.collectPrizes();
                if (prizes != null && prizes.hasCredits()) {
                    rewards.add(new QuestReward(text("lblWebQuestDraftPrizeCredits", prizes.credits), null, List.of()));
                }
                if (prizes != null && prizes.hasIndividualCards()) {
                    rewards.add(new QuestReward(text("lblWebQuestDraftPrizeCards"), null, names(prizes.individualCards)));
                }
                if (prizes != null && prizes.hasBoosterPacks()) {
                    final List<PaperCard> found = new ArrayList<>();
                    for (final BoosterPack pack : prizes.boosterPacks) {
                        found.addAll(pack.getCards());
                    }
                    rewards.add(new QuestReward(text("lblWebQuestDraftPrizePacks", prizes.boosterPacks.size()), null, names(found)));
                }
                if (prizes != null && prizes.selectRareFromSets()) {
                    // The champion picks a rare card of the tournament's sets. The question goes to the browser
                    PaperCard rare = GuiBase.getInterface().chooseCard(text("lblSelectACard"), text("lblSelectKeepCard"), prizes.selectRareCards);
                    if (rare == null) {
                        rare = prizes.selectRareCards.get(0);
                    }
                    prizes.addSelectedCard(rare);
                    rewards.add(new QuestReward(text("lblWebQuestDraftPrizeRare"), null, List.of(rare.getName())));
                }
                if (place == 1) {
                    quest.getAchievements().addDraftToken();
                    rewards.add(new QuestReward(text("lblWebQuestDraftPrizeToken"), null, List.of()));
                }
            }
            if (ask.keep()) {
                current.saveToRegularDraft();
            }
            final String title = current.getTitle();
            // The drafted cards join the quest's cards, the deck joins its decks, and the tournament's finish is counted and saved
            current.addToQuestDecks();
            QuestDraftUtils.cancelFurtherMatches();
            channel.send(owner.page(false));
            channel.send(page(new QuestDraftPrizes(title, place, rewards)));
        });
    }
}
