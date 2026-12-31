package forge.web.rogue;

import forge.util.ThreadScope;
import forge.gamemodes.rogue.RogueDeck;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.gamemodes.rogue.RogueRun;
import forge.gamemodes.rogue.RogueRunHistoryEntry;
import forge.gamemodes.rogue.RogueTutorial;
import forge.gamemodes.rogue.RogueTutorialTriggers;
import forge.gamemodes.rogue.TextHelper;
import forge.gamemodes.rogue.effect.CustomRunModification;
import forge.gamemodes.rogue.effect.DescensionLevel;
import forge.gamemodes.rogue.flow.RogueFlow;
import forge.gamemodes.rogue.flow.RogueStart;
import forge.item.PaperCard;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.TextTranslation;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.Menu;
import forge.web.WebSession.RoguePage;
import forge.web.WebSession.Stage;
import forge.web.match.NetplaySeat;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.FromBrowser.RogueAether;
import forge.web.protocol.FromBrowser.RogueAnswer;
import forge.web.protocol.FromBrowser.RogueBegin;
import forge.web.protocol.FromBrowser.RogueSelect;
import forge.web.protocol.ToBrowser.RogueCommanderRow;
import forge.web.protocol.ToBrowser.RogueHistoryRow;
import forge.web.protocol.ToBrowser.RogueRunRow;
import forge.web.protocol.ToBrowser.RogueStanding;
import forge.web.protocol.ToBrowser.Rogues;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Rogue Commander on the web (Forja-Mágica). This part opens the mode, starts a run with one of the curated commanders, abandons
 * the run in progress and lists the past runs. The rules stay in forge.gamemodes.rogue: its RogueFlow runs here as it does on
 * desktop and in the mobile app, and asks the browser its questions through {@link WebRogueDecisions}.
 *
 * <p>The flow runs on one thread of its own, one job at a time, as the mobile app runs it. The thread waits there for the
 * player's answers. Its name must not start with "Game": ThreadUtil.isGameThread tests that prefix. The run files and the
 * player's progress are shared by every session, so only the host may use the page.
 */
public final class WebRogue implements IHasForgeLog {
    private static final int HISTORY_ROWS = 30;
    /** The curated commanders, read once: their files do not change while the server runs. */
    private static volatile List<RogueDeck> roster;

    private static final java.util.Set<WebRogue> LIVE = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private final WebSession session;
    private final WebGuiBase ui;
    private final WebRogueDecisions decisions;
    private final RogueFlow flow;
    private final RogueBattles battles;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        final Thread thread = new Thread(r, "Rogue flow");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicInteger jobs = new AtomicInteger();

    public WebRogue(final WebSession session, final WebGuiBase ui, final NetplaySeat local) {
        this.session = session;
        this.ui = ui;
        this.decisions = new WebRogueDecisions(this);
        this.flow = new RogueFlow(decisions);
        this.battles = new RogueBattles(this, session, ui, local, decisions);
        synchronized (LIVE) {
            LIVE.add(this);
        }
    }

    public static final Commands<WebRogue> COMMANDS = new Commands<WebRogue>()
            .on(Plain.rogueOpen, (r, ch, c) -> r.open(ch))
            .on(Plain.rogueLeave, (r, ch, c) -> r.leavePage())
            .on(Plain.rogueAbandon, (r, ch, c) -> r.command(r.flow::abandon))
            .on(Plain.rogueEnter, (r, ch, c) -> r.command(r.flow::enter))
            .on(Plain.rogueReroll, (r, ch, c) -> r.command(r.flow::rerollPlane))
            .on(RogueSelect.class, (r, ch, s) -> r.command(() -> r.flow.select(s.node())))
            .on(RogueAether.class, (r, ch, a) -> r.command(() -> r.aether(a)))
            .on(RogueBegin.class, (r, ch, b) -> r.command(() -> r.begin(b)))
            .on(RogueAnswer.class, (r, ch, a) -> r.answer(a));

    RogueBattles battles() {
        return battles;
    }

    /** The player is about to leave a battle's match. Called before the match is ended. */
    public void leaving() {
        battles.leaving(flow);
    }

    /** The player left a battle's match. back says the page is open again. */
    public void leftMatch(final boolean back) {
        battles.leftMatch(flow);
    }

    /** Work that must follow what runs now, such as the step after a match: always runs, in order. */
    void queue(final Runnable job) {
        jobs.incrementAndGet();
        execute(job);
    }

    /** On the flow thread: nothing else reads or writes the progress meanwhile. */
    private void aether(final RogueAether ask) {
        final String[] told = RogueAethers.act(RogueMetaProgress.getInstance(), ask);
        if (told != null) {
            decisions.showMessage(told[0], told[1]);
        }
    }

    private boolean onPage() {
        return session.hosting() && session.stage() instanceof RoguePage;
    }

    private void open(final BrowserChannel channel) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof Menu || now instanceof RoguePage)) {
            return;
        }
        if (now instanceof RoguePage || session.move(now, new RoguePage())) {
            // What the mode's home tells each time it opens, as desktop's start page does: stories between runs, then due tutorials
            if (!submitIfIdle(() -> {
                flow.load();
                flow.betweenRuns();
                RogueTutorialTriggers.onStartPage(RogueMetaProgress.getInstance()).forEach(decisions::showTutorial);
            })) {
                send(channel);
            }
        }
    }

    private void leavePage() {
        final Stage now = session.stage();
        if (now instanceof RoguePage) {
            // The run timer stops while the player is away. A question that is open stays open, and is asked again on the way back
            submitIfIdle(flow::save);
            session.move(now, new Menu());
        }
    }

    /** Sends the page to a browser that connects or comes back. */
    public void send(final BrowserChannel channel) {
        ui.runBackgroundTask("Rogue Commander", () -> {
            try {
                channel.send(page());
            } catch (final RuntimeException ex) {
                netLog.error(ex, "Rogue Commander page failed");
                session.tell(WebSession.error(text("lblWebRogueFailed", String.valueOf(ex.getMessage()))));
            }
        });
    }

    /** Sends the page to the session's browsers, after a step or when a question opens. */
    void push() {
        if (!onPage()) {
            return;
        }
        try {
            session.tell(page());
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Rogue Commander page failed");
        }
    }

    /** A player's command: ignored while another job runs, and shows the question again while one waits. */
    private void command(final Runnable job) {
        if (onPage() && !submitIfIdle(job)) {
            push();
        }
    }

    private boolean submitIfIdle(final Runnable job) {
        if (!jobs.compareAndSet(0, 1)) {
            return false;
        }
        execute(job);
        return true;
    }

    private void execute(final Runnable job) {
        executor.execute(ThreadScope.wrap(() -> {
            try {
                job.run();
            } catch (final RuntimeException ex) {
                recover(ex);
            } finally {
                jobs.decrementAndGet();
                push();
            }
        }));
    }

    /** The run in memory may be half changed, so the last save replaces it. */
    private void recover(final RuntimeException ex) {
        netLog.error(ex, "Rogue Commander step failed");
        flow.setRun(null);
        final String message = flow.load().isPresent() ? "lblRogueStepFailed" : "lblRogueStepFailedNoRun";
        session.tell(WebSession.error(text(message)));
    }

    private void answer(final RogueAnswer answer) {
        if (onPage()) {
            decisions.answer(answer);
        }
    }

    /** Ends what a test left open in every session: a question nobody will answer, and the run in memory. */
    public static void resetAll() {
        synchronized (LIVE) {
            LIVE.forEach(WebRogue::reset);
        }
    }

    private void reset() {
        decisions.cancel();
        final java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
        executor.execute(() -> {
            flow.setRun(null);
            done.complete(null);
        });
        done.join();
    }

    private void begin(final RogueBegin begin) {
        RogueDeck deck = null;
        for (final RogueDeck candidate : roster()) {
            if (candidate.getName().equals(begin.deck())) {
                deck = candidate;
            }
        }
        if (deck == null) {
            return;
        }
        final RogueStart start = new RogueStart(deck, false, EnumSet.noneOf(CustomRunModification.class), begin.descension());
        if (!start.canBegin(RogueMetaProgress.getInstance())) {
            session.tell(WebSession.error(text("lblWebRogueCannotBegin")));
            return;
        }
        flow.begin(start);
    }

    private static List<RogueDeck> roster() {
        List<RogueDeck> decks = roster;
        if (decks == null) {
            decks = List.copyOf(RogueStart.roster(false));
            roster = decks;
        }
        // Unlocked first, as the start page lists them: what is unlocked changes as the player progresses
        final List<RogueDeck> sorted = new ArrayList<>(decks);
        sorted.sort(java.util.Comparator.comparing((RogueDeck d) -> !d.isUnlocked()).thenComparing(RogueDeck::getName));
        return sorted;
    }

    private Rogues page() {
        final RogueMetaProgress progress = RogueMetaProgress.getInstance();
        final RogueStanding standing = new RogueStanding(progress.getTotalRunsStarted(), progress.getTotalRunsCompleted(), progress.getTotalRunsWon(),
                progress.getTotalMatchesWon(), progress.getTotalMatchesLost(), progress.getTotalEchoes(), progress.getTotalSparks(),
                progress.isDescensionModeUnlocked(), DescensionLevel.getMaxLevel(), TextHelper.formatHoursMinutesSeconds(progress.getTotalPlaytimeMillis()));
        final List<RogueCommanderRow> commanders = new ArrayList<>();
        for (final RogueDeck deck : roster()) {
            final PaperCard card = deck.getCommanderCard();
            final String commander = deck.getCommanderCardName();
            commanders.add(new RogueCommanderRow(deck.getName(), commander, card == null ? null : card.getImageKey(false),
                    blankToNull(translated(deck.getDescription())), blankToNull(translated(deck.getThemeDescription())), deck.isUnlocked(),
                    deck.isUnlocked() ? null : translated(deck.getUnlockDescription()),
                    deck.getStartDeck() == null ? 0 : deck.getStartDeck().getMain().countAll(), progress.getRunsWonWithCommander(commander),
                    progress.isDescensionModeUnlocked() ? progress.getMaxDescensionUnlocked(commander) : 0));
        }
        final List<RogueHistoryRow> history = new ArrayList<>();
        final List<RogueRunHistoryEntry> past = progress.getRunHistory();
        // Newest first
        for (int i = past.size() - 1; i >= 0 && history.size() < HISTORY_ROWS; i--) {
            final RogueRunHistoryEntry entry = past.get(i);
            history.add(new RogueHistoryRow(entry.getCommanderName(), outcome(entry.getShownOutcome()), blankToNull(entry.getOutcomeDetail()),
                    blankToNull(entry.getTimestamp()), entry.getFormattedRunTime(), entry.getDescensionLevel()));
        }
        final RogueRun run = flow.run();
        final WebRogueDecisions.Pending open = decisions.open();
        return new Rogues(standing, commanders, run == null ? null : runRow(run), history, open == null ? null : open.question(),
                jobs.get() > 0 && open == null, run == null || run.getPath() == null ? null : RogueMaps.map(flow, run), RogueAethers.view(progress));
    }

    private static RogueRunRow runRow(final RogueRun run) {
        final String commander = run.getCommanderDisplay().name();
        PaperCard card = null;
        if (run.getCurrentDeck() != null) {
            for (final PaperCard candidate : run.getCurrentDeck().getCommanders()) {
                card = card == null ? candidate : card;
            }
        }
        return new RogueRunRow(commander, card == null ? null : card.getImageKey(false), run.getCurrentLife(), run.getMaxLife(), run.getCurrentGold(),
                run.getCurrentDeck() == null ? 0 : run.getCurrentDeck().getMain().countAll(),
                run.getPath() == null ? 0 : run.getPath().getCompletedCount(), run.getPath() == null ? 0 : run.getPath().getNodeCount(),
                run.getDescensionLevel(), TextHelper.formatHoursMinutesSeconds(run.getRunTimeMillis()));
    }

    /** Whether a tutorial is told on the web. The ones about the desktop's own windows are not. */
    static boolean told(final RogueTutorial tutorial) {
        return tutorial != RogueTutorial.MATCH_UI && tutorial != RogueTutorial.MATCH_CARD_HIGHLIGHTING
                && tutorial != RogueTutorial.MATCH_PHASES_AND_YIELDS && tutorial != RogueTutorial.CARD_SELECTION_ZOOM
                && tutorial != RogueTutorial.DECK_EDITOR;
    }

    /** The outcome in the player's language, as the History page words it. */
    private static String outcome(final String outcome) {
        return switch (outcome == null ? "" : outcome) {
            case "VICTORY" -> text("lblRogueHistoryVictory");
            case "DEFEAT" -> text("lblRogueHistoryDefeat");
            case "ABANDONED" -> text("lblRogueHistoryAbandoned");
            default -> outcome == null ? "" : outcome;
        };
    }

    static String blankToNull(final String text) {
        return text == null || text.isBlank() ? null : text;
    }

    /** What the mode's rules word in English, without the markers of the card previews and in the player's language. */
    static String translated(final String text) {
        return text == null ? null : TextTranslation.translate(TextHelper.stripPreviewMarkers(text).replace("**", ""));
    }

    static String text(final String key, final Object... args) {
        return Localizer.getInstance().getMessage(key, args);
    }
}
