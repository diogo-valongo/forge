package forge.web.conquest;

import forge.model.PlayerData;
import forge.deck.Deck;
import forge.deck.DeckFormat;
import forge.gamemodes.planarconquest.ConquestCommander;
import forge.gamemodes.planarconquest.ConquestController;
import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestEvent.ChaosWheelOutcome;
import forge.gamemodes.planarconquest.ConquestPlane;
import forge.gamemodes.planarconquest.ConquestPlaneData;
import forge.gamemodes.planarconquest.ConquestPreferences;
import forge.gamemodes.planarconquest.ConquestPreferences.CQPref;
import forge.gamemodes.planarconquest.ConquestUtil;
import forge.gamemodes.quest.QuestUtil;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgeConstants;
import forge.model.FModel;
import forge.util.FileUtil;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.TextTranslation;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.ConquestPage;
import forge.web.WebSession.Menu;
import forge.web.WebSession.Stage;
import forge.web.deck.DeckWorkspace;
import forge.web.match.NetplaySeat;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.ConquestAetherAsk;
import forge.web.protocol.FromBrowser.ConquestChoicesAsk;
import forge.web.protocol.FromBrowser.ConquestCollectionAsk;
import forge.web.protocol.FromBrowser.ConquestExile;
import forge.web.protocol.FromBrowser.ConquestCommanderAsk;
import forge.web.protocol.FromBrowser.ConquestCommanderOp;
import forge.web.protocol.FromBrowser.ConquestDelete;
import forge.web.protocol.FromBrowser.ConquestLoad;
import forge.web.protocol.FromBrowser.ConquestMove;
import forge.web.protocol.FromBrowser.ConquestNew;
import forge.web.protocol.FromBrowser.ConquestPlaneswalk;
import forge.web.protocol.FromBrowser.ConquestPlaneswalkerAsk;
import forge.web.protocol.FromBrowser.ConquestRename;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.ToBrowser.ConquestAether;
import forge.web.protocol.ToBrowser.ConquestCard;
import forge.web.protocol.ToBrowser.ConquestChoices;
import forge.web.protocol.ToBrowser.ConquestCommanderRow;
import forge.web.protocol.ToBrowser.ConquestPlaneChoice;
import forge.web.protocol.ToBrowser.ConquestRow;
import forge.web.protocol.ToBrowser.ConquestStanding;
import forge.web.protocol.ToBrowser.ConquestTravel;
import forge.web.protocol.ToBrowser.ConquestWorld;
import forge.web.protocol.ToBrowser.Conquests;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Planar Conquest on the web (Forja-Mágica): the port of the mobile app's conquest screens. This part starts a conquest, picks the
 * current one among the saved conquests, renames or deletes one, and shows the current one's standing. The rules stay in
 * forge.gamemodes.planarconquest.
 *
 * <p>The conquest files and FModel's current conquest are shared by every session, so one thread reads or changes them at a time,
 * and only the host may. A name from the page only ever picks one of the saves that exist, and a new name is cleaned as the mobile
 * app cleans it.
 */
public final class WebConquest implements IHasForgeLog {
    /** Guards the conquest files and FModel's current conquest. */
    public static final Object LOCK = new Object();
    private static final String SAVE_FILE = "data.xml";
    private static final int LONGEST_NAME = 50;

    private final WebSession session;
    private final WebGuiBase ui;
    private final DeckWorkspace decks;
    /** The current conquest's map and battles. Used under the conquests' lock. */
    private final ConquestBattles battles;
    /** The current conquest's collection as the page was last sent it. Used under the conquests' lock. */
    private final ConquestCollection cards = new ConquestCollection();

    public WebConquest(final WebSession session, final WebGuiBase ui, final DeckWorkspace decks, final NetplaySeat local) {
        this.session = session;
        this.ui = ui;
        this.decks = decks;
        this.battles = new ConquestBattles(this, session, ui, local);
    }

    /** Makes the Chaos Wheel stop at one outcome, for tests. null lets it spin again. */
    public static void wheelStopsAt(final ChaosWheelOutcome outcome) {
        ConquestBattles.wheel = outcome == null ? ConquestBattles::spin : () -> outcome;
    }

    /** The player is about to leave a battle's match. Called before the match is ended. */
    public void leaving() {
        battles.leaving();
    }

    /** The player left a battle's match. The page is sent with the battle's result. */
    public void leftMatch(final BrowserChannel channel) {
        battles.leftMatch(channel);
    }

    /** Sends the page from a task that already holds the conquests' lock. */
    void sendPage(final BrowserChannel channel) {
        channel.send(page(false));
    }

    public static final Commands<WebConquest> COMMANDS = new Commands<WebConquest>()
            .on(Plain.conquestOpen, (q, ch, c) -> q.open(ch))
            .on(Plain.conquestLeave, (q, ch, c) -> q.leavePage())
            .on(ConquestChoicesAsk.class, (q, ch, a) -> q.choices(ch, a))
            .on(ConquestCommanderAsk.class, (q, ch, a) -> q.commander(ch, a))
            .on(ConquestAetherAsk.class, (q, ch, a) -> q.aether(ch, a))
            .on(ConquestCollectionAsk.class, (q, ch, a) -> q.collection(ch, a.exiled(), a.query(), a.offset(), null))
            .on(ConquestExile.class, (q, ch, e) -> q.collection(ch, e.retrieve(), e.query(), 0, e))
            .on(ConquestPlaneswalk.class, (q, ch, p) -> q.change(ch, () -> q.planeswalk(p.plane())))
            .on(ConquestPlaneswalkerAsk.class, (q, ch, p) -> q.change(ch, () -> q.planeswalker(p.name())))
            .on(ConquestMove.class, (q, ch, m) -> q.change(ch, () -> q.move(m)))
            .on(Plain.conquestBattle, (q, ch, c) -> q.ui.invokeInEdtLater(() -> q.battles.start(false)))
            .on(Plain.conquestChaos, (q, ch, c) -> q.ui.invokeInEdtLater(() -> q.battles.start(true)))
            .on(Plain.conquestResultSeen, (q, ch, c) -> q.resultSeen())
            .on(ConquestNew.class, (q, ch, n) -> q.change(ch, () -> q.create(n)))
            .on(ConquestLoad.class, (q, ch, l) -> q.change(ch, () -> q.load(l.name())))
            .on(ConquestRename.class, (q, ch, r) -> q.change(ch, () -> q.rename(r.name(), r.to())))
            .on(ConquestDelete.class, (q, ch, d) -> q.change(ch, () -> q.delete(d.name())));

    private void open(final BrowserChannel channel) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof Menu || now instanceof ConquestPage)) {
            return;
        }
        if (now instanceof ConquestPage || session.move(now, new ConquestPage())) {
            send(channel);
        }
    }

    private void leavePage() {
        final Stage now = session.stage();
        if (now instanceof ConquestPage) {
            session.move(now, new Menu());
        }
    }

    /** Sends the page. Reading the saved conquests reads their files, so it runs as a background task. */
    public void send(final BrowserChannel channel) {
        ui.runBackgroundTask("Conquests", () -> {
            synchronized (LOCK) {
                try {
                    channel.send(page(false));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Conquest page failed");
                    session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** A change to the conquests, made only from the Conquest page. It answers with the page, or with what went wrong. */
    private void change(final BrowserChannel channel, final Change change) {
        if (!session.hosting() || !(session.stage() instanceof ConquestPage)) {
            return;
        }
        // A deck open in the editor saves into the conquest it was opened from, which these changes replace, move or remove
        if (decks.editingConquestDeck()) {
            session.tell(WebSession.error(text("lblWebConquestEditing")));
            return;
        }
        ui.runBackgroundTask("Conquests", () -> {
            synchronized (LOCK) {
                try {
                    final Outcome outcome = change.run();
                    if (outcome.problem() != null) {
                        session.tell(WebSession.error(outcome.problem()));
                    }
                    channel.send(page(outcome.made()));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Conquest change failed");
                    session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** Answers a question about the Aether. A pull changes the conquest's cards and shards, so the page is sent after it. */
    private void aether(final BrowserChannel channel, final ConquestAetherAsk ask) {
        if (!session.hosting() || !(session.stage() instanceof ConquestPage)) {
            return;
        }
        // A deck open in the editor was opened with the cards the conquest had then
        if (ask.pull() && decks.editingConquestDeck()) {
            session.tell(WebSession.error(text("lblWebConquestEditing")));
            return;
        }
        ui.runBackgroundTask("Conquest Aether", () -> {
            synchronized (LOCK) {
                try {
                    final ConquestData model = current();
                    if (model == null) {
                        return;
                    }
                    final ConquestAether answer = ConquestAetherPulls.answer(model, ask);
                    if (answer.pulled() != null) {
                        channel.send(page(false));
                    }
                    channel.send(answer);
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Conquest Aether failed");
                    session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** Sends a page of the collection or the exile, after the trade named, if any. A trade changes the conquest, so the page follows it. */
    private void collection(final BrowserChannel channel, final boolean exiled, final String query, final int offset, final ConquestExile trade) {
        if (!session.hosting() || !(session.stage() instanceof ConquestPage)) {
            return;
        }
        // A deck open in the editor was opened with the cards the conquest had then
        if (trade != null && decks.editingConquestDeck()) {
            session.tell(WebSession.error(text("lblWebConquestEditing")));
            return;
        }
        ui.runBackgroundTask("Conquest collection", () -> {
            synchronized (LOCK) {
                try {
                    final ConquestData model = current();
                    if (model == null) {
                        return;
                    }
                    if (trade != null) {
                        if (!cards.trade(model, trade.retrieve(), trade.index(), trade.name())) {
                            session.tell(WebSession.error(text("lblWebConquestCollectionStale")));
                        }
                        channel.send(page(false));
                    }
                    channel.send(cards.page(model, exiled, query, offset));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Conquest collection failed");
                    session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    /** What unlocking the conquest's next plane costs, as the mobile app counts it: more for each plane already unlocked. */
    private static int unlockCost(final ConquestData model) {
        final ConquestPreferences prefs = FModel.getConquestPreferences();
        return prefs.getPrefInt(CQPref.PLANESWALK_FIRST_UNLOCK) + prefs.getPrefInt(CQPref.PLANESWALK_UNLOCK_INCREASE) * (model.getUnlockedPlaneCount() - 1);
    }

    private static ConquestTravel travel(final ConquestData model) {
        final List<ConquestWorld> worlds = new ArrayList<>();
        for (final ConquestPlane plane : startingPlanes()) {
            final PaperCard picture = plane.getPlaneCards().isEmpty() ? null : plane.getPlaneCards().get(0);
            worlds.add(new ConquestWorld(plane.getName(), plane.getName().replace('_', ' '), TextTranslation.translate(plane.getDescription().replace("\\n", "\n")),
                    plane.getEventCount(), model.isPlaneUnlocked(plane), plane == model.getCurrentPlane(), picture == null ? null : picture.getImageKey(false)));
        }
        // The plane the conquest is on, then the ones it can travel to, then the rest
        worlds.sort(Comparator.comparing((ConquestWorld w) -> !w.current()).thenComparing(w -> !w.unlocked())
                .thenComparing(ConquestWorld::title, String.CASE_INSENSITIVE_ORDER));
        final List<ConquestCard> walkers = new ArrayList<>();
        for (final PaperCard card : model.getSortedPlaneswalkers()) {
            walkers.add(card(card));
        }
        return new ConquestTravel(worlds, unlockCost(model), model.getPlaneswalkEmblems(), walkers);
    }

    /** Travels to an unlocked plane, or unlocks the plane with emblems, as the mobile app's Planeswalk button does. */
    private Outcome planeswalk(final String name) {
        final ConquestData model = current();
        if (model == null) {
            return Outcome.DONE;
        }
        final ConquestPlane plane = startingPlane(name);
        if (plane == null || battles.chaosWaits()) {
            return Outcome.problem(text("lblWebConquestCantMove"));
        }
        if (model.isPlaneUnlocked(plane)) {
            if (plane != model.getCurrentPlane()) {
                model.planeswalkTo(plane);
                model.saveData();
            }
            return Outcome.DONE;
        }
        final int cost = unlockCost(model);
        if (!model.spendPlaneswalkEmblems(cost)) {
            return Outcome.problem(text("lblWebConquestNoEmblems", cost, model.getPlaneswalkEmblems()));
        }
        model.unlockPlane(plane);
        model.saveData();
        return Outcome.DONE;
    }

    private Outcome planeswalker(final String name) {
        final ConquestData model = current();
        if (model == null) {
            return Outcome.DONE;
        }
        for (final PaperCard card : model.getSortedPlaneswalkers()) {
            if (card.getName().equals(name)) {
                if (model.getPlaneswalker() != card) {
                    model.setPlaneswalker(card);
                    model.saveData();
                }
                return Outcome.DONE;
            }
        }
        return Outcome.problem(text("lblWebConquestFailed", String.valueOf(name)));
    }

    private void resultSeen() {
        synchronized (LOCK) {
            battles.resultSeen();
        }
    }

    private Outcome move(final ConquestMove ask) {
        final ConquestData model = current();
        final String problem = model == null ? null : battles.move(model, ask.region(), ask.row(), ask.col());
        return problem == null ? Outcome.DONE : Outcome.problem(problem);
    }

    private interface Change {
        Outcome run();
    }

    /** problem is what to tell the player, or null when the change was made. made says a new conquest now exists. */
    private record Outcome(String problem, boolean made) {
        static final Outcome DONE = new Outcome(null, false);

        static Outcome problem(final String problem) {
            return new Outcome(problem, false);
        }
    }

    private static String text(final String key, final Object... args) {
        return Localizer.getInstance().getMessage(key, args);
    }

    /** The folders of the saved conquests. A conquest is saved in a folder with its name, with "_" for each space. */
    private static List<File> saves() {
        final File[] folders = new File(PlayerData.folder(ForgeConstants.CONQUEST_SAVE_DIR, "conquest")).listFiles(f -> f.isDirectory() && new File(f, SAVE_FILE).isFile());
        return folders == null ? List.of() : List.of(folders);
    }

    private static String folderName(final String name) {
        return name.replace(' ', '_');
    }

    /** A name the page sent is only ever used to pick one of the saves that exist, never to build a path of its own. */
    private static File existing(final String name) {
        if (name == null) {
            return null;
        }
        for (final File folder : saves()) {
            if (folder.getName().equals(folderName(name))) {
                return folder;
            }
        }
        return null;
    }

    private static boolean taken(final String name) {
        for (final File folder : saves()) {
            if (folder.getName().equalsIgnoreCase(folderName(name))) {
                return true;
            }
        }
        return false;
    }

    /** The planes a conquest can start on, which are the ones it can ever reach. */
    private static List<ConquestPlane> startingPlanes() {
        final List<ConquestPlane> planes = new ArrayList<>();
        for (final ConquestPlane plane : FModel.getPlanes()) {
            if (!plane.isUnreachable()) {
                planes.add(plane);
            }
        }
        return planes;
    }

    private static ConquestPlane startingPlane(final String name) {
        for (final ConquestPlane plane : startingPlanes()) {
            if (plane.getName().equals(name)) {
                return plane;
            }
        }
        return null;
    }

    private static PaperCard named(final List<PaperCard> cards, final String name) {
        for (final PaperCard card : cards) {
            if (card.getName().equals(name)) {
                return card;
            }
        }
        return null;
    }

    private static List<ConquestCard> cards(final List<PaperCard> cards) {
        final List<ConquestCard> out = new ArrayList<>();
        for (final PaperCard card : cards) {
            out.add(card(card));
        }
        out.sort(Comparator.comparing(ConquestCard::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    private static ConquestCard card(final PaperCard card) {
        return new ConquestCard(card.getName(), card.getImageKey(false));
    }

    /** What a new conquest can start with: a plane's commanders, and with a commander named, the planeswalkers that go with it. */
    private void choices(final BrowserChannel channel, final ConquestChoicesAsk ask) {
        if (!session.hosting() || !(session.stage() instanceof ConquestPage)) {
            return;
        }
        ui.runBackgroundTask("Conquest choices", () -> {
            synchronized (LOCK) {
                try {
                    final ConquestPlane plane = startingPlane(ask.plane());
                    if (plane == null) {
                        session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ask.plane()))));
                        return;
                    }
                    final List<PaperCard> commanders = plane.getAwardableCommanders();
                    final PaperCard commander = ask.commander() == null ? null : named(commanders, ask.commander());
                    channel.send(new ConquestChoices(plane.getName(), commander == null ? null : commander.getName(), cards(commanders),
                            commander == null ? List.of() : cards(ConquestUtil.getStartingPlaneswalkerOptions(commander, plane))));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Conquest choices failed");
                    session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ex.getMessage()))));
                }
            }
        });
    }

    private Conquests page(final boolean made) {
        resume();
        final ConquestData current = current();
        final List<ConquestRow> saved = new ArrayList<>();
        for (final File folder : saves()) {
            // The current conquest is newer in memory than on disk
            final ConquestData data = current != null && current.getDirectory().equals(folder) ? current : new ConquestData(folder);
            // The reader leaves a save it cannot read without a location, and the mobile app cannot open it either
            if (data.getCurrentLocation() == null || data.getPlaneswalker() == null) {
                netLog.warn("Could not read the conquest {}", folder.getName());
                continue;
            }
            saved.add(new ConquestRow(data.getName(), data.getProgress(), data.getCurrentPlane().getName(), data.getAEtherShards(),
                    data.getUnlockedCardCount()));
        }
        saved.sort(Comparator.comparing(ConquestRow::name, String.CASE_INSENSITIVE_ORDER));
        final List<ConquestPlaneChoice> planes = new ArrayList<>();
        for (final ConquestPlane plane : startingPlanes()) {
            final PaperCard picture = plane.getPlaneCards().isEmpty() ? null : plane.getPlaneCards().get(0);
            planes.add(new ConquestPlaneChoice(plane.getName(), plane.getName().replace('_', ' '), TextTranslation.translate(plane.getDescription().replace("\\n", "\n")),
                    plane.getEventCount(), picture == null ? null : picture.getImageKey(false)));
        }
        return new Conquests(saved, current == null ? null : standing(current), current == null ? List.of() : commanders(current), planes, made,
                current == null ? null : battles.map(current), current == null ? null : battles.result(), current == null ? null : travel(current));
    }

    /** The loaded conquest, when its save still exists. */
    static ConquestData current() {
        final ConquestData model = FModel.getConquest().getModel();
        return model == null || model.getCurrentLocation() == null || !new File(model.getDirectory(), SAVE_FILE).isFile() ? null : model;
    }

    /** The mobile app opens the conquest last played when its conquest screens open. The web does the same the first time the page is read. */
    private void resume() {
        if (FModel.getConquest().getModel() != null) {
            return;
        }
        final File folder = existing(FModel.getConquestPreferences().getPref(CQPref.CURRENT_CONQUEST));
        if (folder != null) {
            final ConquestData data = new ConquestData(folder);
            if (data.getCurrentLocation() != null && data.getPlaneswalker() != null) {
                FModel.getConquest().setModel(data);
            }
        }
    }

    private static ConquestStanding standing(final ConquestData model) {
        final ConquestPlane plane = model.getCurrentPlane();
        final ConquestPlaneData here = model.getCurrentPlaneData();
        final ConquestCommander commander = model.getSelectedCommander();
        int commanders = 0;
        for (final ConquestCommander ignored : model.getCommanders()) {
            commanders++;
        }
        return new ConquestStanding(model.getName(), model.getProgress(), plane.getName().replace('_', ' '),
                model.getCurrentLocation().getRegion().getName(), card(commander.getCard()), card(model.getPlaneswalker()),
                model.getAEtherShards(), model.getPlaneswalkEmblems(), model.getUnlockedCardCount(), commanders,
                model.getUnlockedPlaneCount(), model.getAccessiblePlaneCount(), here.getConqueredCount(), plane.getEventCount(),
                here.getTotalWins(), here.getTotalLosses());
    }

    /** The conquest's commanders, the one in use first and then by name, each with why its deck cannot be played, if it cannot. */
    private static List<ConquestCommanderRow> commanders(final ConquestData model) {
        final ConquestCommander selected = model.getSelectedCommander();
        final List<ConquestCommanderRow> rows = new ArrayList<>();
        for (final ConquestCommander commander : model.getCommanders()) {
            final Deck deck = commander.getDeck();
            final ConquestPlane origin = commander.getOriginPlane();
            rows.add(new ConquestCommanderRow(commander.getCard().getName(), commander.getCard().getImageKey(false),
                    origin == null ? null : origin.getName().replace('_', ' '), commander.getRecord().getWins(), commander.getRecord().getLosses(),
                    deck.getMain().countAll(), deckProblem(commander), commander == selected));
        }
        rows.sort(Comparator.comparing((ConquestCommanderRow r) -> !r.selected()).thenComparing(ConquestCommanderRow::name, String.CASE_INSENSITIVE_ORDER));
        return rows;
    }

    /** Why the commander's deck cannot be played, as the mobile app's commander screen says it, or null. */
    static String deckProblem(final ConquestCommander commander) {
        final String problem = DeckFormat.PlanarConquest.getDeckConformanceProblem(commander.getDeck());
        return problem == null ? null : text("lblCantSelectDeckBecause", commander.getName(), TextTranslation.translate(problem));
    }

    /** Puts a commander in use for the battles, or opens its deck in the deck editor. */
    private void commander(final BrowserChannel channel, final ConquestCommanderAsk ask) {
        if (!session.hosting() || !(session.stage() instanceof ConquestPage) || ask.op() == null) {
            return;
        }
        ui.runBackgroundTask("Conquest commander", () -> {
            Deck toEdit = null;
            String conquest = null;
            synchronized (LOCK) {
                try {
                    final ConquestData model = current();
                    final ConquestCommander commander = model == null ? null : ConquestDecks.commander(model.getName(), ask.name());
                    if (commander == null) {
                        session.tell(WebSession.error(text("lblWebConquestDeckGone", String.valueOf(ask.name()))));
                    } else if (ask.op() == ConquestCommanderOp.edit) {
                        toEdit = commander.getDeck();
                        conquest = model.getName();
                    } else {
                        // As in the mobile app, a commander whose deck cannot be played is not put in use
                        final String problem = deckProblem(commander);
                        if (problem != null) {
                            session.tell(WebSession.error(problem));
                        } else if (model.getSelectedCommander() != commander) {
                            model.setSelectedCommander(commander);
                            model.saveData();
                        }
                    }
                    channel.send(page(false));
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Conquest commander change failed");
                    session.tell(WebSession.error(text("lblWebConquestFailed", String.valueOf(ex.getMessage()))));
                }
            }
            // Outside the lock: the editor takes its own lock first and the conquests' lock second, on every save
            if (toEdit != null) {
                decks.openConquestDeck(toEdit, conquest, ask.name(), channel);
            }
        });
    }

    private static void remember(final String name) {
        FModel.getConquestPreferences().setPref(CQPref.CURRENT_CONQUEST, name);
        FModel.getConquestPreferences().save();
    }

    private Outcome load(final String name) {
        final File folder = existing(name);
        if (folder == null) {
            return Outcome.problem(text("lblWebConquestNotFound", String.valueOf(name)));
        }
        final ConquestData data = new ConquestData(folder);
        if (data.getCurrentLocation() == null || data.getPlaneswalker() == null) {
            return Outcome.problem(text("lblWebConquestFailed", name));
        }
        FModel.getConquest().setModel(data);
        battles.forget();
        cards.forget();
        remember(data.getName());
        return Outcome.DONE;
    }

    private Outcome delete(final String name) {
        final File folder = existing(name);
        if (folder == null) {
            return Outcome.problem(text("lblWebConquestNotFound", String.valueOf(name)));
        }
        final ConquestController conquest = FModel.getConquest();
        if (conquest.getModel() != null && conquest.getModel().getDirectory().equals(folder)) {
            conquest.setModel(null);
            battles.forget();
        cards.forget();
        }
        // As the mobile app does, the conquest's folder goes with its decks
        FileUtil.deleteDirectory(folder);
        return folder.exists() ? Outcome.problem(text("lblWebConquestFailed", name)) : Outcome.DONE;
    }

    /** Why a new name cannot be used, or null. */
    private static String nameProblem(final String name) {
        if (name.isEmpty() || name.length() > LONGEST_NAME) {
            return text("lblPleaseSpecifyConquestName");
        }
        try {
            // Where the system's file names cannot hold the name's letters, say so instead of failing halfway through the save
            new File(PlayerData.folder(ForgeConstants.CONQUEST_SAVE_DIR, "conquest"), folderName(name)).toPath();
        } catch (final InvalidPathException ex) {
            return text("lblWebQuestBadName");
        }
        return taken(name) ? text("lblConquestNameExistsPleasePickAnotherName") : null;
    }

    private Outcome rename(final String name, final String to) {
        final File folder = existing(name);
        if (folder == null) {
            return Outcome.problem(text("lblWebConquestNotFound", String.valueOf(name)));
        }
        final String wanted = to == null ? "" : QuestUtil.cleanString(to).trim();
        if (wanted.equals(name)) {
            return Outcome.DONE;
        }
        final String problem = nameProblem(wanted);
        if (problem != null) {
            return Outcome.problem(problem);
        }
        final ConquestData loaded = FModel.getConquest().getModel();
        final boolean isCurrent = loaded != null && loaded.getDirectory().equals(folder);
        final ConquestData data = isCurrent ? loaded : new ConquestData(folder);
        data.rename(wanted);
        if (!data.getDirectory().isDirectory()) {
            return Outcome.problem(text("lblWebConquestFailed", name));
        }
        if (isCurrent) {
            // The decks are kept in the conquest's folder, which has moved
            FModel.getConquest().setModel(data);
        }
        if (name.equals(FModel.getConquestPreferences().getPref(CQPref.CURRENT_CONQUEST))) {
            remember(wanted);
        }
        return Outcome.DONE;
    }

    /** Starts a conquest as the mobile app's New Conquest screens do. */
    private Outcome create(final ConquestNew ask) {
        final String name = ask.name() == null ? "" : QuestUtil.cleanString(ask.name()).trim();
        final String problem = nameProblem(name);
        if (problem != null) {
            return Outcome.problem(problem);
        }
        final ConquestPlane plane = startingPlane(ask.plane());
        if (plane == null) {
            return Outcome.problem(text("lblWebConquestFailed", String.valueOf(ask.plane())));
        }
        final PaperCard commander = ask.commander() == null ? null : named(plane.getAwardableCommanders(), ask.commander());
        if (commander == null) {
            return Outcome.problem(text("lblWebConquestFailed", String.valueOf(ask.commander())));
        }
        final PaperCard planeswalker = ask.planeswalker() == null ? null
                : named(ConquestUtil.getStartingPlaneswalkerOptions(commander, plane), ask.planeswalker());
        if (planeswalker == null) {
            return Outcome.problem(text("lblWebConquestFailed", String.valueOf(ask.planeswalker())));
        }
        final ConquestController conquest = FModel.getConquest();
        final ConquestData data = new ConquestData(name, plane, planeswalker, commander);
        conquest.setModel(data);
        battles.forget();
        cards.forget();
        // The starting deck is saved with the conquest
        conquest.getDecks().add(data.getSelectedCommander().getDeck());
        data.saveData();
        remember(name);
        return new Outcome(null, true);
    }
}
