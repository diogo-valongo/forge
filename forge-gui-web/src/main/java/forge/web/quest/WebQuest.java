package forge.web.quest;

import forge.deck.Deck;
import forge.gamemodes.quest.data.DeckConstructionRules;
import forge.game.GameFormat;
import forge.game.GameType;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.QuestMode;
import forge.gamemodes.quest.QuestUtil;
import forge.gamemodes.quest.QuestWorld;
import forge.gamemodes.quest.StartingPoolPreferences;
import forge.gamemodes.quest.data.QuestData;
import forge.gamemodes.quest.data.QuestPreferences.QPref;
import forge.gamemodes.quest.io.QuestDataIO;
import forge.item.PaperCard;
import forge.item.PreconDeck;
import forge.localinstance.properties.ForgeConstants;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.Menu;
import forge.web.WebSession.QuestPage;
import forge.web.WebSession.Stage;
import forge.web.deck.DeckFacts;
import forge.web.deck.DeckStore;
import forge.web.deck.DeckWorkspace;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.FromBrowser.QuestDeck;
import forge.web.protocol.FromBrowser.QuestDeckOp;
import forge.web.protocol.FromBrowser.QuestDelete;
import forge.web.protocol.FromBrowser.QuestLoad;
import forge.web.protocol.FromBrowser.QuestNew;
import forge.web.protocol.ToBrowser.QuestDeckRow;
import forge.web.protocol.ToBrowser.QuestRow;
import forge.web.protocol.ToBrowser.QuestStanding;
import forge.web.protocol.ToBrowser.QuestWorldChoice;
import forge.web.protocol.ToBrowser.Quests;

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
    /** The quest files and FModel's current quest are shared by every session, so one session reads or changes them at a time. */
    private static final Object QUESTS = QuestDecks.LOCK;

    private final WebSession session;
    private final WebGuiBase ui;
    private final DeckWorkspace decks;

    public WebQuest(final WebSession session, final WebGuiBase ui, final DeckWorkspace decks) {
        this.session = session;
        this.ui = ui;
        this.decks = decks;
    }

    public static final Commands<WebQuest> COMMANDS = new Commands<WebQuest>()
            .on(Plain.questOpen, (q, ch, c) -> q.open(ch))
            .on(Plain.questLeave, (q, ch, c) -> q.leavePage())
            .on(QuestNew.class, (q, ch, n) -> q.change(ch, () -> q.create(n)))
            .on(QuestLoad.class, (q, ch, l) -> q.change(ch, () -> q.load(l.name())))
            .on(QuestDelete.class, (q, ch, d) -> q.change(ch, () -> q.delete(d.name())))
            .on(QuestDeck.class, (q, ch, d) -> q.deck(ch, d));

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
                    channel.send(page(outcome.made()));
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

    /** problem is what to tell the player, or null when the change was made. made says a new quest now exists. */
    private record Outcome(String problem, boolean made) {
        static final Outcome DONE = new Outcome(null, false);

        static Outcome problem(final String problem) {
            return new Outcome(problem, false);
        }
    }

    private static String text(final String key, final Object... args) {
        return Localizer.getInstance().getMessage(key, args);
    }

    private static File[] saves() {
        final File[] files = new File(ForgeConstants.QUEST_SAVE_DIR).listFiles((dir, name) -> name.endsWith(SAVE_SUFFIX));
        return files == null ? new File[0] : files;
    }

    private static File save(final String name) {
        return new File(ForgeConstants.QUEST_SAVE_DIR, name + SAVE_SUFFIX);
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

    private Quests page(final boolean made) {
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
        return new Quests(saved, standing(), formats, precons, worlds, made);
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
    private static QuestStanding standing() {
        final QuestController quest = FModel.getQuest();
        if (quest.getAssets() == null || quest.getName() == null || !save(quest.getName()).isFile()) {
            return null;
        }
        final QuestWorld world = quest.getWorld();
        return new QuestStanding(quest.getName(), quest.getMode() == QuestMode.Fantasy,
                quest.getDeckConstructionRules() == DeckConstructionRules.Commander, quest.getAchievements().getDifficulty(), quest.getLevel(),
                quest.getAchievements().getWin(), quest.getAchievements().getLost(), quest.getAchievements().getWinStreakCurrent(),
                quest.getAchievements().getWinStreakBest(), quest.getAssets().getCredits(), quest.getAssets().getLife(quest.getMode()),
                quest.getAssets().getCardPool().countAll(), deckRows(quest), usedDeck(quest), world == null ? null : world.getName(),
                quest.getFormat() == null ? null : quest.getFormat().getName());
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

    private static String newDeckProblem(final QuestController quest, final String name) {
        final String problem = DeckStore.nameProblem(name);
        if (problem != null) {
            return problem;
        }
        for (final Deck deck : quest.getMyDecks()) {
            if (deck.getName().equalsIgnoreCase(name)) {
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
        quest.save();
        remember(name);
        return new Outcome(null, true);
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
