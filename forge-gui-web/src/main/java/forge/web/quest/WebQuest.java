package forge.web.quest;

import forge.model.PlayerData;
import forge.card.CardEdition;
import forge.deck.Deck;
import forge.gamemodes.quest.data.DeckConstructionRules;
import forge.game.GameFormat;
import forge.game.GameType;
import forge.game.GameView;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.gamemodes.quest.QuestEvent;
import forge.gamemodes.quest.QuestEventChallenge;
import forge.gamemodes.quest.QuestEventDuel;
import forge.gamemodes.quest.QuestWinLoseController;
import forge.gui.UiCommand;
import forge.gui.interfaces.IButton;
import forge.gui.interfaces.IWinLoseView;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.localinstance.skin.FSkinProp;
import forge.player.GamePlayerUtil;
import forge.web.match.NetplaySeat;
import forge.web.match.WebGuiGame;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.QuestMode;
import forge.gamemodes.quest.QuestUtil;
import forge.gamemodes.quest.QuestUtilUnlockSets;
import forge.gamemodes.quest.QuestWorld;
import forge.gamemodes.quest.StartingPoolPreferences;
import forge.gamemodes.quest.bazaar.IQuestBazaarItem;
import forge.gamemodes.quest.bazaar.QuestItemType;
import forge.gamemodes.quest.bazaar.QuestPetController;
import forge.gamemodes.quest.bazaar.QuestStallDefinition;
import forge.gamemodes.quest.data.QuestAssets;
import forge.gamemodes.quest.data.QuestData;
import forge.gamemodes.quest.data.QuestPreferences.QPref;
import forge.gamemodes.quest.io.QuestDataIO;
import forge.item.InventoryItem;
import forge.item.PaperCard;
import forge.item.PreconDeck;
import forge.localinstance.properties.ForgeConstants;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.TextTranslation;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.Menu;
import forge.web.WebSession.Playing;
import forge.web.WebSession.QuestPage;
import forge.web.WebSession.Stage;
import forge.web.deck.DeckFacts;
import forge.web.deck.DeckStore;
import forge.web.deck.DeckWorkspace;
import forge.web.limited.OfflineDraft;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.FromBrowser.QuestDeck;
import forge.web.protocol.FromBrowser.QuestDeckOp;
import forge.web.protocol.FromBrowser.QuestCatalog;
import forge.web.protocol.FromBrowser.QuestDeckRename;
import forge.web.protocol.FromBrowser.QuestDelete;
import forge.web.protocol.FromBrowser.QuestBazaarBuy;
import forge.web.protocol.FromBrowser.QuestChallenge;
import forge.web.protocol.FromBrowser.QuestDraftEnter;
import forge.web.protocol.FromBrowser.QuestDraftLeave;
import forge.web.protocol.FromBrowser.QuestDraftToken;
import forge.web.protocol.FromBrowser.QuestDuel;
import forge.web.protocol.FromBrowser.QuestLoad;
import forge.web.protocol.FromBrowser.QuestNew;
import forge.web.protocol.FromBrowser.QuestPrepare;
import forge.web.protocol.FromBrowser.QuestTrade;
import forge.web.protocol.FromBrowser.QuestTravel;
import forge.web.protocol.FromBrowser.QuestUnlock;
import forge.web.protocol.ToBrowser.QuestBazaar;
import forge.web.protocol.ToBrowser.QuestBazaarItem;
import forge.web.protocol.ToBrowser.QuestChallengeRow;
import forge.web.protocol.ToBrowser.QuestMatch;
import forge.web.protocol.ToBrowser.QuestDeckRow;
import forge.web.protocol.ToBrowser.QuestDuelRow;
import forge.web.protocol.ToBrowser.QuestPrep;
import forge.web.protocol.ToBrowser.QuestResult;
import forge.web.protocol.ToBrowser.QuestReward;
import forge.web.protocol.ToBrowser.QuestRow;
import forge.web.protocol.ToBrowser.QuestShop;
import forge.web.protocol.ToBrowser.QuestShopItem;
import forge.web.protocol.ToBrowser.QuestStall;
import forge.web.protocol.ToBrowser.QuestStanding;
import forge.web.protocol.ToBrowser.QuestUnlockOffer;
import forge.web.protocol.ToBrowser.QuestUnlocked;
import forge.web.protocol.ToBrowser.QuestUnlocks;
import forge.web.protocol.ToBrowser.QuestWorldChoice;
import forge.web.protocol.ToBrowser.Quests;

import org.apache.commons.lang3.tuple.ImmutablePair;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quest mode for the web GUI (Forja-Mágica). This first part covers what desktop's "New Quest" and "Load Quest" screens do: start a
 * quest, pick the current one among the saved quests, delete one, and show the current quest's standing. Decks, duels, the shop and
 * the rest of the mode come in later parts and are not reachable from the page yet.
 *
 * Kept apart from the upstream module's classes on purpose, so that syncing with upstream touches as little as possible.
 */
public final class WebQuest implements IHasForgeLog {
    private static final String SAVE_SUFFIX = ".dat";
    private static final int LONGEST_NAME = 40;
    private static final int MOST_DIFFICULT = 3;
    /** How long leaving a duel waits for the rewards of a game that has just ended. Longer than a question to the browser stays open. */
    private static final long SETTLE_MILLIS = 6 * 60_000L;
    /** The quest files and FModel's current quest are shared by every session, so one session reads or changes them at a time. */
    private static final Object QUESTS = QuestDecks.LOCK;

    private final WebSession session;
    private final WebGuiBase ui;
    private final DeckWorkspace decks;
    private final NetplaySeat local;
    /** The duels the page was last sent, which a duel is started from by its place in this list. Read and written under the quests' lock. */
    private List<QuestEventDuel> offered = List.of();
    /** The challenges the page was last sent, in its order. Read and written under the quests' lock. */
    private List<QuestEventChallenge> challenges = List.of();
    /** The duel being played, until its result is recorded. Written under the quests' lock, and read under it except by leaving(). */
    private volatile Duel playing;
    /** The last duel's result, until the page has shown it. Read and written under the quests' lock. */
    private QuestResult result;
    /** The current quest's shop as the page was last sent it. Used under the quests' lock. */
    private final QuestCardShop shop = new QuestCardShop();
    /** The current quest's draft tournaments. */
    private final QuestTournaments tournaments;

    public WebQuest(final WebSession session, final WebGuiBase ui, final DeckWorkspace decks, final NetplaySeat local) {
        this.session = session;
        this.ui = ui;
        this.decks = decks;
        this.local = local;
        this.tournaments = new QuestTournaments(this, session, ui, decks, local);
    }

    /** The tournament draft this session is picking in, or null. */
    public OfflineDraft draft() {
        return tournaments.draft();
    }

    /** A duel in progress. settle is the result screen's logic for the last game that ended, or null before a game has ended. */
    private static final class Duel {
        private final HostedMatch match;
        private final String opponent;
        private final List<QuestReward> rewards = new ArrayList<>();
        private QuestWinLoseController settle;
        /** The result screen's logic made as the player walked out of a match that was not over, or null. It holds the match as lost. */
        private volatile QuestWinLoseController walkout;
        /** Games that have ended and whose rewards are not worked out yet. Leaving the match waits for them, so a win is never taken for a walkout. */
        private int ending;

        Duel(final HostedMatch match, final String opponent) {
            this.match = match;
            this.opponent = opponent;
        }
    }

    public static final Commands<WebQuest> COMMANDS = new Commands<WebQuest>()
            .on(Plain.questOpen, (q, ch, c) -> q.open(ch))
            .on(Plain.questLeave, (q, ch, c) -> q.leavePage())
            .on(QuestNew.class, (q, ch, n) -> q.change(ch, () -> q.create(n)))
            .on(QuestLoad.class, (q, ch, l) -> q.change(ch, () -> q.load(l.name())))
            .on(QuestDelete.class, (q, ch, d) -> q.change(ch, () -> q.delete(d.name())))
            .on(QuestDeck.class, (q, ch, d) -> q.deck(ch, d))
            .on(QuestDeckRename.class, (q, ch, r) -> q.renameDeck(ch, r))
            // A match is started on the host UI thread, like every other match
            .on(QuestDuel.class, (q, ch, d) -> q.ui.invokeInEdtLater(() -> q.startDuel(d.index(), false)))
            .on(QuestChallenge.class, (q, ch, c) -> q.ui.invokeInEdtLater(() -> q.startDuel(c.index(), true)))
            .on(Plain.questResultSeen, (q, ch, c) -> q.resultSeen())
            .on(Plain.questShop, (q, ch, c) -> q.shop(ch, null))
            .on(Plain.questShopSellExtras, (q, ch, c) -> q.shop(ch, new QuestTrade(true, -1, "", 0)))
            .on(QuestTrade.class, (q, ch, t) -> q.shop(ch, t))
            .on(QuestCatalog.class, (q, ch, c) -> q.catalog(ch, c))
            .on(Plain.questBazaar, (q, ch, c) -> q.bazaar(ch, null))
            .on(QuestBazaarBuy.class, (q, ch, b) -> q.bazaar(ch, b))
            .on(QuestPrepare.class, (q, ch, p) -> q.prepare(ch, p))
            .on(QuestTravel.class, (q, ch, t) -> q.change(ch, () -> q.travel(t.world())))
            .on(QuestUnlock.class, (q, ch, u) -> q.unlock(ch, u))
            .on(Plain.questDrafts, (q, ch, c) -> q.tournaments.send(ch))
            .on(QuestDraftEnter.class, (q, ch, e) -> q.tournaments.enter(ch, e))
            .on(Plain.questDraftCancel, (q, ch, c) -> q.tournaments.cancel())
            .on(Plain.questDraftDeck, (q, ch, c) -> q.tournaments.editDeck(ch))
            .on(Plain.questDraftBegin, (q, ch, c) -> q.tournaments.begin(ch))
            .on(QuestDraftToken.class, (q, ch, t) -> q.tournaments.spendToken(ch, t))
            .on(QuestDraftLeave.class, (q, ch, l) -> q.tournaments.leave(ch, l))
            // A match is started on the host UI thread, like every other match
            .on(Plain.questDraftNext, (q, ch, c) -> q.ui.invokeInEdtLater(q.tournaments::next));

    private void open(final BrowserChannel channel) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof Menu || now instanceof QuestPage)) {
            return;
        }
        if (now instanceof QuestPage || session.move(now, new QuestPage())) {
            send(channel);
        }
    }

    private void leavePage() {
        final Stage now = session.stage();
        if (now instanceof QuestPage) {
            session.move(now, new Menu());
        }
    }

    /** Sends the page. Reading the saved quests reads their files, so it runs as a background task. */
    public void send(final BrowserChannel channel) {
        ui.runBackgroundTask("Quests", () -> {
            synchronized (QUESTS) {
                channel.send(page(false));
            }
        });
    }

    /** A change to the quests, made only from the Quest page. It answers with the page, or with what went wrong. */
    private void change(final BrowserChannel channel, final Change change) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage)) {
            return;
        }
        ui.runBackgroundTask("Quests", () -> {
            synchronized (QUESTS) {
                try {
                    final Outcome outcome = change.run();
                    if (outcome.problem() != null) {
                        session.tell(WebSession.error(outcome.problem()));
                    }
                    channel.send(page(outcome.made(), outcome.unlocked()));
                } catch (final RuntimeException | IOException ex) {
                    netLog.error(ex, "Quest change failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    private interface Change {
        Outcome run() throws IOException;
    }

    /** problem is what to tell the player, or null when the change was made. made says a new quest now exists, and unlocked is the set the change unlocked. */
    private record Outcome(String problem, boolean made, QuestUnlocked unlocked) {
        static final Outcome DONE = new Outcome(null, false, null);

        static Outcome problem(final String problem) {
            return new Outcome(problem, false, null);
        }
    }

    private static String text(final String key, final Object... args) {
        return Localizer.getInstance().getMessage(key, args);
    }

    private static File[] saves() {
        final File[] files = new File(PlayerData.folder(ForgeConstants.QUEST_SAVE_DIR, "quest")).listFiles((dir, name) -> name.endsWith(SAVE_SUFFIX));
        return files == null ? new File[0] : files;
    }

    private static File save(final String name) {
        return new File(PlayerData.folder(ForgeConstants.QUEST_SAVE_DIR, "quest"), name + SAVE_SUFFIX);
    }

    /** A name the page sent is only ever used to pick one of the saves that exist, never to build a path of its own. */
    private static File existing(final String name) {
        if (name == null) {
            return null;
        }
        for (final File file : saves()) {
            if (file.getName().equals(name + SAVE_SUFFIX)) {
                return file;
            }
        }
        return null;
    }

    Quests page(final boolean made) {
        return page(made, null);
    }

    private Quests page(final boolean made, final QuestUnlocked unlocked) {
        resume();
        final List<QuestRow> saved = new ArrayList<>();
        for (final File file : saves()) {
            try {
                final QuestData data = QuestDataIO.loadData(file);
                saved.add(new QuestRow(data.getName(), data.getMode() == QuestMode.Fantasy, data.deckConstructionRules == DeckConstructionRules.Commander,
                        data.getAchievements().getDifficulty(), data.getAchievements().getWin(), data.getAchievements().getLost(),
                        data.getAssets().getCredits(), data.getWorldId()));
            } catch (final IOException | RuntimeException ex) {
                // Desktop skips a quest it cannot read too
                netLog.warn(ex, "Could not read the quest {}", file.getName());
            }
        }
        saved.sort(Comparator.comparing(QuestRow::name, String.CASE_INSENSITIVE_ORDER));
        final List<String> formats = new ArrayList<>();
        for (final GameFormat format : FModel.getFormats().getSanctionedList()) {
            formats.add(format.getName());
        }
        final List<String> precons = new ArrayList<>();
        for (final PreconDeck precon : QuestController.getPrecons()) {
            precons.add(precon.getName());
        }
        precons.sort(String.CASE_INSENSITIVE_ORDER);
        final List<QuestWorldChoice> worlds = new ArrayList<>();
        for (final QuestWorld world : FModel.getWorlds()) {
            worlds.add(new QuestWorldChoice(world.getName(), world.getFormat() != null));
        }
        return new Quests(saved, standing(), result, formats, precons, worlds, made, unlocked);
    }

    /** Desktop opens the quest last played when its quest screens open. The web does the same the first time the page is read. */
    private void resume() {
        if (FModel.getQuest().getAssets() != null) {
            return;
        }
        final String last = FModel.getQuestPreferences().getPref(QPref.CURRENT_QUEST);
        for (final File file : saves()) {
            if (file.getName().equals(last)) {
                try {
                    FModel.getQuest().load(QuestDataIO.loadData(file));
                } catch (final IOException | RuntimeException ex) {
                    netLog.warn(ex, "Could not open the last quest {}", file.getName());
                }
                return;
            }
        }
    }

    /** The loaded quest, when its save still exists. */
    private QuestStanding standing() {
        final QuestController quest = FModel.getQuest();
        if (quest.getAssets() == null || quest.getName() == null || !save(quest.getName()).isFile()) {
            return null;
        }
        final QuestWorld world = quest.getWorld();
        return new QuestStanding(quest.getName(), quest.getMode() == QuestMode.Fantasy,
                quest.getDeckConstructionRules() == DeckConstructionRules.Commander, quest.getAchievements().getDifficulty(), quest.getLevel(),
                quest.getAchievements().getWin(), quest.getAchievements().getLost(), quest.getAchievements().getWinStreakCurrent(),
                quest.getAchievements().getWinStreakBest(), quest.getAssets().getCredits(), quest.getAssets().getLife(quest.getMode()),
                quest.getAssets().getCardPool().countAll(), deckRows(quest), usedDeck(quest), duelRows(quest), challengeRows(quest),
                QuestUtil.nextChallengeInWins(), quest.getMatchLength(), prep(quest),
                world == null ? null : world.getName(),
                quest.getFormat() == null ? null : quest.getFormat().getName(), QuestUtil.travelLosesChallenges(), unlocks(quest));
    }

    /** Desktop offers to unlock a set while the quest has an unlock to spend and is not in a world with cards of its own. */
    private static QuestUnlocks unlocks(final QuestController quest) {
        if (quest.getMainFormat() == null || !quest.getMainFormat().canUnlockSets() || quest.getWorldFormat() != null
                || quest.getMainFormat().getLockedSets().isEmpty()) {
            return null;
        }
        final int tokens = quest.getUnlocksTokens();
        final List<QuestUnlockOffer> offers = new ArrayList<>();
        if (tokens > 0) {
            for (final ImmutablePair<CardEdition, Integer> offer : QuestUtilUnlockSets.unlockPrices(quest)) {
                offers.add(new QuestUnlockOffer(offer.left.getCode(), offer.left.getName(), offer.right));
            }
        }
        // An unlock is earned every so many wins, and each unlocked set spends one
        final int each = Math.max(1, FModel.getQuestPreferences().getPrefInt(QPref.WINS_UNLOCK_SET));
        final int nextIn = tokens > 0 ? 0 : Math.max(1, (quest.getMainFormat().getUnlocksUsed() + 1) * each - quest.getAchievements().getWin());
        return new QuestUnlocks(tokens, nextIn, offers);
    }

    /** Desktop's travel between worlds, for one of the worlds that exist. The page has warned about the challenges it loses. */
    private Outcome travel(final String name) {
        final QuestController quest = FModel.getQuest();
        if (quest.getAssets() == null || quest.getName() == null || playing != null) {
            return Outcome.DONE;
        }
        final QuestWorld world = name == null ? null : FModel.getWorlds().get(name);
        if (world == null) {
            return Outcome.problem(text("lblWebQuestFailed", String.valueOf(name)));
        }
        if (quest.getWorld() != world) {
            QuestUtil.travelTo(world);
        }
        return Outcome.DONE;
    }

    /** Unlocks a set at the price the page showed, and answers with the page and the bonus cards. */
    private void unlock(final BrowserChannel channel, final QuestUnlock ask) {
        // The bonus cards join the quest's cards, and a deck open in the editor was read before them
        if (decks.editingQuestDeck()) {
            session.tell(WebSession.error(text("lblWebQuestUnlockEditing")));
            return;
        }
        change(channel, () -> {
            final QuestController quest = FModel.getQuest();
            if (quest.getAssets() == null || quest.getName() == null || playing != null) {
                return Outcome.DONE;
            }
            final QuestUnlocks now = unlocks(quest);
            CardEdition wanted = null;
            if (now != null && now.tokens() > 0 && ask.code() != null) {
                for (final ImmutablePair<CardEdition, Integer> offer : QuestUtilUnlockSets.unlockPrices(quest)) {
                    if (offer.left.getCode().equals(ask.code()) && offer.right == ask.price()) {
                        wanted = offer.left;
                    }
                }
            }
            if (wanted == null) {
                return Outcome.problem(text("lblWebQuestUnlockStale"));
            }
            if (ask.price() > quest.getAssets().getCredits()) {
                return Outcome.problem(text("lblWebQuestShopTooDear", String.valueOf(ask.price() - quest.getAssets().getCredits())));
            }
            // Desktop's unlock: it pays, adds the set to the format, gives the bonus cards and saves the quest
            quest.getAssets().subtractCredits(ask.price());
            final List<String> cards = new ArrayList<>();
            for (final PaperCard card : QuestUtilUnlockSets.doUnlock(quest, wanted)) {
                cards.add(card.getName());
            }
            cards.sort(String.CASE_INSENSITIVE_ORDER);
            return new Outcome(null, false, new QuestUnlocked(wanted.getName(), cards));
        });
    }

    /** The duels desktop's Duels screen would offer now. They are kept, so that a duel is started by its place in the list. */
    private List<QuestDuelRow> duelRows(final QuestController quest) {
        final List<QuestEventDuel> duels = quest.getDuelsManager() == null ? null : quest.getDuelsManager().generateDuels();
        offered = duels == null ? List.of() : duels;
        final List<QuestDuelRow> rows = new ArrayList<>();
        for (final QuestEventDuel duel : offered) {
            // The duel against an opponent picked at random hides who it is and how hard, as on desktop
            rows.add(new QuestDuelRow(duel.getTitle(), duel.getDifficulty().name(), TextTranslation.translate(duel.getDescription()), duel.getIsRandomMatch() || !duel.showDifficulty()));
        }
        return rows;
    }

    /**
     * The challenges desktop's Challenges screen would offer now. Each win counts towards the next one, and the quest remembers
     * which are on offer, so they are the same when the page is read again.
     */
    private List<QuestChallengeRow> challengeRows(final QuestController quest) {
        final List<QuestEventChallenge> now = new ArrayList<>();
        final List<QuestChallengeRow> rows = new ArrayList<>();
        try {
            quest.regenerateChallenges();
            for (final Object id : quest.getAchievements().getCurrentChallenges()) {
                final QuestEventChallenge c = quest.getChallenges().get(id.toString());
                if (c == null) {
                    continue;
                }
                now.add(c);
                final List<InventoryItem> cards = c.getCardRewardList();
                rows.add(new QuestChallengeRow(TextTranslation.translate(c.getTitle()), c.getDifficulty().name(), TextTranslation.translate(c.getDescription()), c.getCreditsReward(),
                        cards == null ? 0 : cards.size(), c.getHumanLife(), c.getAILife(), c.getHumanDeck() == null, c.isRepeatable(), c.isPersistent()));
            }
        } catch (final RuntimeException ex) {
            // A world's challenge file that cannot be read must not take the quest's page with it
            netLog.error(ex, "Could not read the quest's challenges");
        }
        challenges = now;
        return rows;
    }

    /** The slot of the plant and the slot of the pet, as desktop numbers them. The plant is found by its English name. */
    private static final int PLANT_SLOT = 0;
    private static final int PET_SLOT = 1;
    private static final String PLANT = "Plant";

    /** What a Fantasy quest takes into its matches. A Classic quest has none of it, as on desktop. */
    private static QuestPrep prep(final QuestController quest) {
        if (quest.getMode() != QuestMode.Fantasy) {
            return null;
        }
        final QuestAssets assets = quest.getAssets();
        final List<String> pets = new ArrayList<>();
        for (final QuestPetController pet : quest.getPetsStorage().getAvaliablePets(PET_SLOT, assets)) {
            pets.add(pet.getName());
        }
        final String pet = quest.getSelectedPet(PET_SLOT);
        return new QuestPrep(quest.getPetsStorage().getAvaliablePets(PLANT_SLOT, assets).isEmpty() ? null : quest.getSelectedPet(PLANT_SLOT) != null,
                pets, pets.contains(pet) ? pet : null, matchLengths(assets),
                assets.hasItem(QuestItemType.ZEPPELIN) ? Math.max(1, assets.getItemLevel(QuestItemType.ZEPPELIN)) : 0);
    }

    /** The match lengths the quest's charms allow: desktop's list on its Duels screen. */
    private static List<Integer> matchLengths(final QuestAssets assets) {
        final List<Integer> lengths = new ArrayList<>();
        if (assets.hasItem(QuestItemType.CHARM_VIM)) {
            lengths.add(1);
        }
        lengths.add(3);
        if (assets.hasItem(QuestItemType.CHARM)) {
            lengths.add(5);
        }
        return lengths;
    }

    /** Changes what a Fantasy quest takes into its matches, and sends the page. Each change is saved, as on desktop. */
    private void prepare(final BrowserChannel channel, final QuestPrepare ask) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage) || ask.op() == null) {
            return;
        }
        ui.runBackgroundTask("Quests", () -> {
            synchronized (QUESTS) {
                try {
                    final QuestController quest = FModel.getQuest();
                    if (quest.getAssets() == null || quest.getName() == null || quest.getMode() != QuestMode.Fantasy || playing != null) {
                        return;
                    }
                    final QuestPrep now = prep(quest);
                    final String value = ask.value();
                    boolean changed = false;
                    switch (ask.op()) {
                        case plant -> {
                            if (now.plant() != null) {
                                quest.selectPet(PLANT_SLOT, "true".equals(value) ? PLANT : null);
                                changed = true;
                            }
                        }
                        case pet -> {
                            if (value == null || now.pets().contains(value)) {
                                quest.selectPet(PET_SLOT, value);
                                changed = true;
                            }
                        }
                        case matchLength -> {
                            if (value != null && value.matches("[135]") && now.matchLengths().contains(Integer.valueOf(value))) {
                                quest.setMatchLength(value);
                                changed = true;
                            }
                        }
                        case zeppelin -> {
                            if (now.zeppelin() == 1) {
                                // Desktop's zeppelin: the challenges on offer are drawn again, once until the next match is over
                                quest.getAchievements().setCurrentChallenges(null);
                                quest.getAssets().setItemLevel(QuestItemType.ZEPPELIN, 2);
                                changed = true;
                            }
                        }
                        default -> { }
                    }
                    if (changed) {
                        quest.save();
                    }
                    channel.send(page(false));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Quest preparation failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** Sends a Fantasy quest's bazaar, after the purchase if there is one. */
    private void bazaar(final BrowserChannel channel, final QuestBazaarBuy buy) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage)) {
            return;
        }
        ui.runBackgroundTask("Quest bazaar", () -> {
            synchronized (QUESTS) {
                try {
                    final QuestController quest = FModel.getQuest();
                    if (quest.getAssets() == null || quest.getName() == null || quest.getMode() != QuestMode.Fantasy || playing != null) {
                        return;
                    }
                    final QuestAssets assets = quest.getAssets();
                    String bought = null;
                    if (buy != null) {
                        IQuestBazaarItem wanted = null;
                        if (buy.stall() != null && quest.getBazaar().getStallNames().contains(buy.stall())) {
                            for (final IQuestBazaarItem item : quest.getBazaar().getItems(quest, buy.stall())) {
                                if (TextTranslation.translate(item.getPurchaseName()).equals(buy.item())) {
                                    wanted = item;
                                }
                            }
                        }
                        final int cost = wanted == null ? -1 : wanted.getBuyingPrice(assets);
                        if (cost < 0) {
                            session.tell(WebSession.error(text("lblWebQuestShopStale")));
                        } else if (cost > assets.getCredits()) {
                            session.tell(WebSession.error(text("lblWebQuestShopTooDear", String.valueOf(cost - assets.getCredits()))));
                        } else {
                            // Desktop's purchase: it pays, applies the item and saves the quest
                            QuestUtil.buyQuestItem(wanted);
                            bought = TextTranslation.translate(wanted.getPurchaseName());
                        }
                    }
                    final List<QuestStall> stalls = new ArrayList<>();
                    for (final String name : quest.getBazaar().getStallNames()) {
                        final QuestStallDefinition stall = quest.getBazaar().getStall(name);
                        final List<QuestBazaarItem> items = new ArrayList<>();
                        for (final IQuestBazaarItem item : quest.getBazaar().getItems(quest, name)) {
                            items.add(new QuestBazaarItem(TextTranslation.translate(item.getPurchaseName()),
                                    TextTranslation.translate(String.valueOf(item.getPurchaseDescription(assets))), item.getBuyingPrice(assets),
                                    item.getSellingPrice(assets)));
                        }
                        stalls.add(new QuestStall(name, TextTranslation.translate(stall.getDisplayName()), TextTranslation.translate(stall.getFluff()), items));
                    }
                    channel.send(new QuestBazaar(assets.getCredits(), assets.getLife(quest.getMode()), stalls, bought));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Quest bazaar failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** Sends a page of every card the current quest may hold. Nothing is bought from it. */
    private void catalog(final BrowserChannel channel, final QuestCatalog ask) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage)) {
            return;
        }
        ui.runBackgroundTask("Quest catalog", () -> {
            synchronized (QUESTS) {
                try {
                    final QuestController quest = FModel.getQuest();
                    if (quest.getAssets() == null || quest.getName() == null) {
                        session.tell(WebSession.error(text("lblWebQuestNone")));
                        return;
                    }
                    channel.send(shop.catalog(quest, ask.query(), ask.offset()));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Quest catalog failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** Sends the shop, after the trade if there is one. A trade's index of -1 sells every extra copy. */
    private void shop(final BrowserChannel channel, final QuestTrade trade) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage)) {
            return;
        }
        // A deck open in the editor was read before the trade, and saving it would bring a sold card back into the deck
        if (trade != null && decks.editingQuestDeck()) {
            session.tell(WebSession.error(text("lblWebQuestShopEditing")));
            return;
        }
        ui.runBackgroundTask("Quest shop", () -> {
            synchronized (QUESTS) {
                try {
                    final QuestController quest = FModel.getQuest();
                    if (quest.getAssets() == null || quest.getName() == null) {
                        session.tell(WebSession.error(text("lblWebQuestNone")));
                        return;
                    }
                    if (playing != null) {
                        return;
                    }
                    String bought = null;
                    List<String> found = null;
                    String problem = null;
                    final int cardsBefore = quest.getAssets().getCardPool().countAll();
                    final long creditsBefore = quest.getAssets().getCredits();
                    if (trade != null && trade.sell() && trade.index() == -1) {
                        shop.sellExtras(quest);
                    } else if (trade != null && trade.sell()) {
                        problem = shop.sell(quest, trade.index(), trade.name(), trade.count()) ? null : text("lblWebQuestShopStale");
                    } else if (trade != null) {
                        final long cost = shop.cost(quest, trade.index(), trade.name(), trade.count());
                        if (cost < 0) {
                            problem = text("lblWebQuestShopStale");
                        } else if (cost > quest.getAssets().getCredits()) {
                            problem = text("lblWebQuestShopTooDear", String.valueOf(cost - quest.getAssets().getCredits()));
                        } else {
                            found = shop.buy(quest, trade.index(), trade.name(), trade.count());
                            bought = trade.name();
                        }
                    }
                    final List<QuestShopItem> stock = shop.stock(quest);
                    if (problem != null) {
                        session.tell(WebSession.error(problem));
                    } else {
                        // Also on a visit without a trade: a first visit stocks the shop, and desktop saves when its shop closes
                        quest.save();
                    }
                    final int limit = quest.getCards().getSellPriceLimit();
                    channel.send(new QuestShop(quest.getAssets().getCredits(), (int) Math.round(quest.getCards().getSellMultiplier() * 100),
                            limit == Integer.MAX_VALUE ? 0 : limit, stock, shop.mine(quest), bought,
                            found == null || found.isEmpty() ? null : found,
                            trade != null && trade.sell() && problem == null ? cardsBefore - quest.getAssets().getCardPool().countAll() : null,
                            trade != null && trade.sell() ? quest.getAssets().getCredits() - creditsBefore : 0));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Quest shop failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    private void resultSeen() {
        synchronized (QUESTS) {
            result = null;
        }
    }

    /** Starts a duel or a challenge as desktop's Duels and Challenges screens do, on the browser's own table. */
    private void startDuel(final int index, final boolean challenge) {
        final Stage from = session.stage();
        if (!session.hosting() || !(from instanceof QuestPage page)) {
            return;
        }
        final QuestEvent duel;
        synchronized (QUESTS) {
            final QuestController quest = FModel.getQuest();
            final List<? extends QuestEvent> list = challenge ? challenges : offered;
            if (quest.getAssets() == null || index < 0 || index >= list.size() || playing != null) {
                return;
            }
            duel = list.get(index);
            // A challenge may hand the player its deck. That deck is played as it is, whatever the quest's rules say
            final Deck deck = duel instanceof QuestEventChallenge c && c.getHumanDeck() != null ? c.getHumanDeck() : QuestUtil.getCurrentDeck();
            if (deck == null) {
                session.tell(WebSession.error(text("lblSelectAQuestDeck")));
                return;
            }
            QuestUtil.setEvent(duel);
            final String problem = FModel.getPreferences().getPrefBoolean(FPref.ENFORCE_DECK_LEGALITY)
                    ? QuestUtil.getDeckConformanceProblemsBeforeGame(deck) : null;
            if (problem != null) {
                session.tell(WebSession.error(text("lblInvalidDeckDesc").replace("%n", TextTranslation.translate(problem))));
                return;
            }
            result = null;
        }
        final Playing stage = new Playing(new WebGuiGame(session.settings()), false, false, page);
        if (!session.move(from, stage)) {
            stage.gui().close();
            return;
        }
        session.attach(stage.gui());
        try {
            final ServerGameLobby table = local.openAlone(session.playerName(), stage.gui());
            final int seat = local.webSeat();
            ui.playSolo(new WebGuiBase.SoloTable(() -> local.server().getGui(seat), (match, rules, players, human, begin) -> {
                final Duel started = new Duel(match, duel.getOpponentName() == null ? duel.getTitle() : duel.getOpponentName());
                synchronized (QUESTS) {
                    playing = started;
                }
                // The quest's result screen runs after every game of the match, as on desktop
                match.setEndGameHook(() -> gameEnded(started));
                begin.run();
                table.adopt(match, Map.of(human, table.getSlot(seat)));
            }));
            // Desktop's own start: the quest's life, pets and items, the opponent's deck, ante and the match length
            QuestUtil.finishStartingGame();
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not start the quest duel");
            synchronized (QUESTS) {
                playing = null;
            }
            local.endMatch();
            session.move(stage, page);
            session.tell(WebSession.error(text("lblWebSessionMatchFailed", String.valueOf(ex.getMessage()))));
        } finally {
            ui.playSolo(null);
        }
    }

    /** A game of the duel ended. The rewards are worked out off the game's thread, because some ask the player to choose. */
    private void gameEnded(final Duel duel) {
        final GameView game = duel.match.getGameView();
        // A game that ends because the player walked out has no result of its own. The walkout settles the duel
        if (game == null || duel.walkout != null) {
            return;
        }
        synchronized (QUESTS) {
            duel.ending++;
        }
        ui.runBackgroundTask("Quest rewards", () -> {
            synchronized (QUESTS) {
                try {
                    // The player left the match first, and that has settled the duel
                    if (playing != duel) {
                        return;
                    }
                    final QuestWinLoseController screen = new QuestWinLoseController(game, new Rewards(duel.rewards));
                    duel.settle = screen;
                    try {
                        screen.showRewards();
                    } catch (final RuntimeException ex) {
                        // A reward that failed must not lose the win itself
                        netLog.error(ex, "A quest reward failed");
                    }
                    if (game.isMatchOver()) {
                        record(duel, game.isMatchWonBy(GamePlayerUtil.getQuestPlayer()), false);
                    }
                } finally {
                    duel.ending--;
                    QUESTS.notifyAll();
                }
            }
        });
    }

    /** Records the duel's win or loss as desktop's result screen does when it is closed, and keeps what to show on the page. */
    private void record(final Duel duel, final boolean won, final boolean left) {
        try {
            duel.settle.actionOnQuit();
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not record the quest duel");
        }
        result = new QuestResult(duel.opponent, won, left, List.copyOf(duel.rewards));
        playing = null;
    }

    /**
     * The player is about to leave the duel's match. This is called before the match is ended: ending a game in progress names a
     * winner, and desktop's result logic decides who won the match at the moment it is made. Made now, it holds a match that is
     * not over as lost, whatever its length. It takes no lock, because the rewards of a game may hold the quests' lock for as long
     * as the player takes to choose one.
     */
    /** Which kind of quest match is being played or opened. The browser words its warning about leaving by it. */
    public QuestMatch matchKind() {
        return tournaments.inMatch() ? QuestMatch.tournament : QuestMatch.duel;
    }

    public void leaving() {
        if (tournaments.leaving()) {
            return;
        }
        final Duel duel = playing;
        final GameView game = duel == null ? null : duel.match.getGameView();
        if (game != null && !game.isMatchOver() && duel.walkout == null) {
            duel.walkout = new QuestWinLoseController(game, new Rewards(duel.rewards));
        }
    }

    /**
     * The player left the duel's match. A duel that is not over counts as lost, as desktop's "Quit (pay credits)" does. The page is
     * sent in the same step, so that it shows the result. channel is null when no browser is there to show it.
     */
    public void leftMatch(final BrowserChannel channel) {
        if (tournaments.inMatch()) {
            tournaments.leftMatch(channel);
            return;
        }
        ui.runBackgroundTask("Quests", () -> {
            synchronized (QUESTS) {
                Duel duel = playing;
                // A game that has just ended is settled first. Its rewards may be waiting for the player to choose one
                final long until = System.currentTimeMillis() + SETTLE_MILLIS;
                while (duel != null && duel.ending > 0 && System.currentTimeMillis() < until) {
                    try {
                        QUESTS.wait(Math.max(1, until - System.currentTimeMillis()));
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    duel = playing;
                }
                if (duel != null) {
                    final GameView game = duel.match.getGameView();
                    if (duel.walkout != null) {
                        duel.settle = duel.walkout;
                    }
                    if (duel.settle == null && game != null) {
                        duel.settle = new QuestWinLoseController(game, new Rewards(duel.rewards));
                    }
                    if (duel.settle != null) {
                        // Desktop's result screen says what a loss costs. A walkout pays the same
                        duel.rewards.add(new QuestReward(null, text("lblYouHaveLostNCredits",
                                String.valueOf(FModel.getQuestPreferences().getPrefInt(QPref.PENALTY_LOSS))), List.of()));
                        record(duel, false, true);
                    } else {
                        // No game was ever started, so there is nothing to lose
                        FModel.getQuest().setCurrentEvent(null);
                        playing = null;
                    }
                }
                if (channel != null) {
                    channel.send(page(false));
                }
            }
        });
    }

    /** Desktop's quest result screen, as a list of what it would show. Its buttons do nothing here: the web's own match screen has them. */
    private static final class Rewards implements IWinLoseView<IButton> {
        private final List<QuestReward> shown;
        private final IButton button = new NoButton();

        Rewards(final List<QuestReward> shown) {
            this.shown = shown;
        }

        @Override public IButton getBtnContinue() { return button; }
        @Override public IButton getBtnRestart() { return button; }
        @Override public IButton getBtnQuit() { return button; }
        @Override public void hide() { }
        @Override public void showRewards(final Runnable runnable) { runnable.run(); }

        @Override
        public void showCards(final String title, final List<PaperCard> cards) {
            final List<String> names = new ArrayList<>();
            for (final PaperCard card : cards) {
                names.add(card.getName());
            }
            shown.add(new QuestReward(plain(title), null, names));
        }

        @Override
        public void showMessage(final String message, final String title, final FSkinProp icon) {
            shown.add(new QuestReward(plain(title), plain(message), List.of()));
        }

        /** Desktop's texts carry a little HTML for Swing. */
        private static String plain(final String text) {
            return text == null ? null : text.replaceAll("(?i)<br\\s*/?>", "\n").replaceAll("<[^>]+>", "").trim();
        }
    }

    private static final class NoButton implements IButton {
        @Override public boolean isSelected() { return false; }
        @Override public void setSelected(final boolean b0) { }
        @Override public boolean requestFocusInWindow() { return false; }
        @Override public void setCommand(final UiCommand command0) { }
        @Override public void setImage(final FSkinProp color) { }
        @Override public void setTextColor(final int r, final int g, final int b) { }
        @Override public boolean isEnabled() { return false; }
        @Override public void setEnabled(final boolean b0) { }
        @Override public boolean isVisible() { return false; }
        @Override public void setVisible(final boolean b0) { }
        @Override public String getText() { return ""; }
        @Override public void setText(final String text0) { }
        @Override public void setToolTipText(final String s0) { }
        @Override public String getToolTipText() { return ""; }
    }

    /** The quest's decks by name. Each is checked against the quest's deck rules, as desktop checks the deck before a duel. */
    private static List<QuestDeckRow> deckRows(final QuestController quest) {
        final GameType rules = rules(quest);
        final List<QuestDeckRow> rows = new ArrayList<>();
        for (final Deck deck : quest.getMyDecks()) {
            rows.add(new QuestDeckRow(deck.getName(), QuestDecks.size(deck), DeckFacts.problem(deck, rules, null)));
        }
        rows.sort(Comparator.comparing(QuestDeckRow::name, String.CASE_INSENSITIVE_ORDER));
        return rows;
    }

    /** The deck the quest's duels are played with, when it still exists. */
    private static String usedDeck(final QuestController quest) {
        final String name = quest.getCurrentDeck();
        return name != null && quest.getMyDecks().contains(name) ? name : null;
    }

    private static GameType rules(final QuestController quest) {
        return quest.getDeckConstructionRules() == DeckConstructionRules.Commander ? GameType.QuestCommander : GameType.Quest;
    }

    /** A change to the current quest's decks. Creating or opening a deck also opens it in the deck editor. */
    private void deck(final BrowserChannel channel, final QuestDeck ask) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage) || ask.op() == null) {
            return;
        }
        ui.runBackgroundTask("Quests", () -> {
            Deck toEdit = null;
            String questName = null;
            GameType rules = null;
            synchronized (QUESTS) {
                try {
                    final QuestController quest = FModel.getQuest();
                    if (quest.getAssets() == null || quest.getName() == null) {
                        session.tell(WebSession.error(text("lblWebQuestNone")));
                        return;
                    }
                    final String name = ask.name() == null ? "" : ask.name().trim();
                    final String problem;
                    if (ask.op() == QuestDeckOp.create) {
                        problem = newDeckProblem(quest, name);
                        if (problem == null) {
                            quest.getMyDecks().add(new Deck(name));
                            // Desktop plays the quest's duels with the deck last saved in its editor. A first deck is the only choice
                            if (usedDeck(quest) == null) {
                                quest.setCurrentDeck(name);
                            }
                            quest.save();
                        }
                    } else {
                        problem = quest.getMyDecks().contains(name) ? null : text("lblWebQuestDeckGone", name);
                        if (problem == null && ask.op() == QuestDeckOp.delete) {
                            quest.getMyDecks().delete(name);
                            if (name.equals(quest.getCurrentDeck())) {
                                // With one deck left there is nothing to choose, so the duels use it
                                quest.setCurrentDeck(quest.getMyDecks().size() == 1 ? quest.getMyDecks().iterator().next().getName()
                                        : QPref.CURRENT_DECK.getDefault());
                            }
                            quest.save();
                        } else if (problem == null && ask.op() == QuestDeckOp.use) {
                            quest.setCurrentDeck(name);
                            quest.save();
                        }
                    }
                    if (problem != null) {
                        session.tell(WebSession.error(problem));
                    } else if (ask.op() == QuestDeckOp.create || ask.op() == QuestDeckOp.open) {
                        toEdit = quest.getMyDecks().get(name);
                        questName = quest.getName();
                        rules = rules(quest);
                    }
                    channel.send(page(false));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Quest deck change failed");
                    session.tell(WebSession.error(text("lblWebQuestFailed", String.valueOf(ex.getMessage()))));
                }
            }
            // Outside the lock: the editor takes its own lock first and the quests' lock second, on every save
            if (toEdit != null) {
                decks.openQuestDeck(toEdit, questName, rules, channel);
            }
        });
    }

    /**
     * Renames a deck of the current quest, as "Save As" and deleting the old deck do on desktop. The duels go on using it
     * under its new name. A deck open in the editor is saved under the name it was opened with, so it is closed first.
     */
    private void renameDeck(final BrowserChannel channel, final QuestDeckRename ask) {
        if (!session.hosting() || !(session.stage() instanceof QuestPage)) {
            return;
        }
        if (decks.editingQuestDeck()) {
            session.tell(WebSession.error(text("lblWebQuestDeckRenameEditing")));
            return;
        }
        change(channel, () -> {
            final QuestController quest = FModel.getQuest();
            if (quest.getAssets() == null || quest.getName() == null) {
                return Outcome.problem(text("lblWebQuestNone"));
            }
            final String name = ask.name() == null ? "" : ask.name().trim();
            final String to = ask.to() == null ? "" : ask.to().trim();
            final Deck old = quest.getMyDecks().get(name);
            if (old == null) {
                return Outcome.problem(text("lblWebQuestDeckGone", name));
            }
            if (to.equals(old.getName())) {
                return Outcome.DONE;
            }
            final String problem = newDeckProblem(quest, to, old);
            if (problem != null) {
                return Outcome.problem(problem);
            }
            final boolean used = old.getName().equals(quest.getCurrentDeck());
            quest.getMyDecks().delete(old.getName());
            quest.getMyDecks().add(new Deck(old, to));
            if (used) {
                quest.setCurrentDeck(to);
            }
            quest.save();
            return Outcome.DONE;
        });
    }

    private static String newDeckProblem(final QuestController quest, final String name) {
        return newDeckProblem(quest, name, null);
    }

    /** Why a deck of the quest cannot take the name, or null. renamed is the deck that is changing its name, if any. */
    private static String newDeckProblem(final QuestController quest, final String name, final Deck renamed) {
        final String problem = DeckStore.nameProblem(name);
        if (problem != null) {
            return problem;
        }
        for (final Deck deck : quest.getMyDecks()) {
            if (deck != renamed && deck.getName().equalsIgnoreCase(name)) {
                return text("lblWebQuestDeckTaken", deck.getName());
            }
        }
        return null;
    }

    private static void remember(final String name) {
        FModel.getQuestPreferences().setPref(QPref.CURRENT_QUEST, name + SAVE_SUFFIX);
        FModel.getQuestPreferences().save();
    }

    private Outcome load(final String name) throws IOException {
        final File file = existing(name);
        if (file == null) {
            return Outcome.problem(text("lblWebQuestNotFound", String.valueOf(name)));
        }
        FModel.getQuest().load(QuestDataIO.loadData(file));
        remember(FModel.getQuest().getName());
        return Outcome.DONE;
    }

    private Outcome delete(final String name) {
        final File file = existing(name);
        if (file == null) {
            return Outcome.problem(text("lblWebQuestNotFound", String.valueOf(name)));
        }
        final QuestController quest = FModel.getQuest();
        if (quest.getAssets() != null && name.equals(quest.getName())) {
            quest.load(null);
        }
        // As desktop does, the save and its backup both go
        if (!file.delete()) {
            return Outcome.problem(text("lblWebQuestFailed", name));
        }
        new File(file.getPath() + ".bak").delete();
        return Outcome.DONE;
    }

    /** Starts a quest as desktop's New Quest screen does, with that screen's defaults for the choices this page does not offer. */
    private Outcome create(final QuestNew ask) {
        final String name = ask.name() == null ? "" : QuestUtil.cleanString(ask.name()).trim();
        if (name.isEmpty() || name.length() > LONGEST_NAME) {
            return Outcome.problem(text("lblQuestNameEmpty"));
        }
        try {
            // Where the system's file names cannot hold the name's letters, say so instead of failing halfway through the save
            save(name).toPath();
        } catch (final InvalidPathException ex) {
            return Outcome.problem(text("lblWebQuestBadName"));
        }
        if (save(name).exists()) {
            return Outcome.problem(text("lblQuestExists"));
        }
        if (ask.difficulty() < 0 || ask.difficulty() > MOST_DIFFICULT || ask.pool() == null) {
            return Outcome.problem(text("lblWebQuestFailed", name));
        }
        final QuestWorld world = ask.world() == null ? null : FModel.getWorlds().get(ask.world());
        if (ask.world() != null && world == null) {
            return Outcome.problem(text("lblWebQuestFailed", ask.world()));
        }
        Deck startDeck = null;
        GameFormat startFormat = world == null ? null : world.getFormat();
        // A world with a format of its own decides the starting cards, as on desktop
        if (startFormat == null) {
            switch (ask.pool()) {
                case "complete":
                    break;
                case "format":
                    startFormat = sanctioned(ask.format());
                    if (startFormat == null) {
                        return Outcome.problem(text("lblWebQuestFailed", String.valueOf(ask.format())));
                    }
                    break;
                case "precon":
                    final PreconDeck precon = ask.precon() == null ? null : QuestController.getPrecons().get(ask.precon());
                    if (precon == null) {
                        return Outcome.problem(text("lblWebQuestFailed", String.valueOf(ask.precon())));
                    }
                    startDeck = precon.getDeck();
                    break;
                default:
                    return Outcome.problem(text("lblWebQuestFailed", ask.pool()));
            }
        }
        // Prizes come from the same cards as the starting pool, which is desktop's default
        GameFormat prizes = startFormat;
        if (prizes == null && startDeck != null) {
            final Set<String> sets = new HashSet<>();
            for (final Map.Entry<PaperCard, Integer> entry : startDeck.getAllCardsInASinglePool()) {
                sets.add(entry.getKey().getEdition());
            }
            prizes = new GameFormat(text("lblFromDeck"), sets, null);
        }
        final StartingPoolPreferences pool = new StartingPoolPreferences(StartingPoolPreferences.PoolType.BALANCED, new ArrayList<>(), true,
                false, ask.duplicates(), 0);
        final QuestController quest = FModel.getQuest();
        quest.newGame(name, ask.difficulty(), ask.fantasy() ? QuestMode.Fantasy : QuestMode.Classic, prizes, true, startDeck, startFormat,
                world == null ? null : world.getName(), pool, ask.commander() ? DeckConstructionRules.Commander : DeckConstructionRules.Default);
        // The deck the quest starts with is the only one, so it is ready for the first duel
        if (quest.getMyDecks().size() == 1) {
            quest.setCurrentDeck(quest.getMyDecks().iterator().next().getName());
        }
        quest.save();
        remember(name);
        return new Outcome(null, true, null);
    }

    private static GameFormat sanctioned(final String name) {
        if (name != null) {
            for (final GameFormat format : FModel.getFormats().getSanctionedList()) {
                if (format.getName().equals(name)) {
                    return format;
                }
            }
        }
        return null;
    }
}
