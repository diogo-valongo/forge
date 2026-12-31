package forge.web.puzzle;

import forge.LobbyPlayer;
import forge.deck.Deck;
import forge.game.GameEndReason;
import forge.game.GameOutcome;
import forge.game.GameRules;
import forge.game.GameType;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.gamemodes.puzzle.Puzzle;
import forge.gamemodes.puzzle.PuzzleIO;
import forge.gui.GuiBase;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.player.GamePlayerUtil;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.TextTranslation;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.Menu;
import forge.web.WebSession.Playing;
import forge.web.WebSession.PuzzlePage;
import forge.web.WebSession.Stage;
import forge.web.match.NetplaySeat;
import forge.web.match.WebGuiGame;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.FromBrowser.PuzzleStart;
import forge.web.protocol.ToBrowser.PuzzleRow;
import forge.web.protocol.ToBrowser.Puzzles;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Puzzle mode for the web GUI (Forja-Mágica), as desktop's CSubmenuPuzzleSolve plays it: the player picks a puzzle, the game starts
 * from the puzzle's board against the computer, and a win marks the puzzle solved.
 *
 * Kept apart from the upstream module's classes on purpose, so that syncing with upstream touches as little as possible.
 */
public final class WebPuzzle implements IHasForgeLog {
    private final WebSession session;
    private final WebGuiBase ui;
    private final NetplaySeat local;
    /** The player's side of the puzzle being played, to tell whether it won. */
    private volatile LobbyPlayer matchPlayer;

    public WebPuzzle(final WebSession session, final WebGuiBase ui, final NetplaySeat local) {
        this.session = session;
        this.ui = ui;
        this.local = local;
    }

    public static final Commands<WebPuzzle> COMMANDS = new Commands<WebPuzzle>()
            .on(Plain.puzzleOpen, (p, ch, c) -> p.open(ch))
            .on(Plain.puzzleLeave, (p, ch, c) -> p.leavePage())
            // A match is started on the host UI thread, like every other match
            .on(PuzzleStart.class, (p, ch, s) -> p.ui.invokeInEdtLater(() -> p.start(s.file())));

    private void open(final BrowserChannel channel) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof Menu || now instanceof PuzzlePage)) {
            return;
        }
        if (now instanceof PuzzlePage || session.move(now, new PuzzlePage())) {
            send(channel);
        }
    }

    private void leavePage() {
        final Stage now = session.stage();
        if (now instanceof PuzzlePage) {
            session.move(now, new Menu());
        }
    }

    /** Sends the page. Reading the puzzle files reads about four hundred files, so it runs as a background task. */
    public void send(final BrowserChannel channel) {
        ui.runBackgroundTask("Puzzles", () -> channel.send(page()));
    }

    private static List<Puzzle> load() {
        final List<Puzzle> puzzles = new ArrayList<>(PuzzleIO.loadPuzzles(ForgeConstants.PUZZLE_DIR));
        puzzles.sort(Comparator.naturalOrder());
        return puzzles;
    }

    /** The page words the two usual goals itself, by their English names. */
    private static String goal(final String goal) {
        return "win".equalsIgnoreCase(goal) || "survive".equalsIgnoreCase(goal) ? goal : TextTranslation.translate(goal);
    }

    private static Puzzles page() {
        final List<PuzzleRow> rows = new ArrayList<>();
        for (final Puzzle p : load()) {
            rows.add(new PuzzleRow(p.getFilename(), p.getName() == null ? p.getFilename() : p.getName(), goal(p.getGoal()), p.getDifficulty(),
                    p.getTurns(), TextTranslation.translate(p.getDescription()), p.getAIName(), p.isHumanControl(), p.getCompleted()));
        }
        return new Puzzles(rows);
    }

    private void start(final String file) {
        final Stage from = session.stage();
        if (!(from instanceof PuzzlePage page) || file == null) {
            return;
        }
        final Puzzle puzzle = load().stream().filter(p -> file.equals(p.getFilename())).findFirst().orElse(null);
        if (puzzle == null) {
            session.tell(WebSession.error(Localizer.getInstance().getMessage("lblWebPuzzleNotFound", file)));
            return;
        }
        final Playing playing = new Playing(new WebGuiGame(session.settings()), false, false, page);
        if (!session.move(from, playing)) {
            playing.gui().close();
            return;
        }
        session.attach(playing.gui());
        try {
            final ServerGameLobby table = local.openAlone(session.playerName(), playing.gui());
            final int seat = local.webSeat();
            ui.playSolo(new WebGuiBase.SoloTable(() -> local.server().getGui(seat), (match, rules, players, human, begin) -> {
                dress(players, human, puzzle);
                begin.run();
                table.adopt(match, Map.of(human, table.getSlot(seat)));
            }));
            final HostedMatch hosted = GuiBase.getInterface().hostMatch();
            hosted.setStartGameHook(() -> {
                puzzle.applyToGame(hosted.getGame());
                hosted.refreshTitle();
            });
            final List<RegisteredPlayer> players = new ArrayList<>();
            final RegisteredPlayer human = new RegisteredPlayer(new Deck()).setPlayer(GamePlayerUtil.getGuiPlayer());
            hosted.setEndGameHook(() -> {
                final GameOutcome outcome = hosted.getGame() == null ? null : hosted.getGame().getOutcome();
                netLog.info("Puzzle {} ended: {} won by {}", file, outcome == null ? null : outcome.getWinCondition(),
                        outcome == null ? null : outcome.getWinningLobbyPlayer());
                // A game stopped by leaving or closing Forge ends as a draw that still names a winner, so only a real win counts
                final boolean won = outcome != null && !outcome.isDraw() && outcome.getWinCondition() != GameEndReason.Draw && outcome.isWinner(human);
                puzzle.savePuzzleSolve(won);
            });
            human.setStartingHand(0);
            players.add(human);
            final RegisteredPlayer ai = new RegisteredPlayer(new Deck()).setPlayer(GamePlayerUtil.createAiPlayer());
            ai.setStartingHand(0);
            players.add(ai);
            final GameRules rules = new GameRules(GameType.Puzzle);
            rules.setGamesPerMatch(1);
            hosted.startMatch(rules, null, players, human, GuiBase.getInterface().getNewGuiGame());
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not start the puzzle");
            local.endMatch();
            session.move(playing, page);
            session.tell(WebSession.error(Localizer.getInstance().getMessage("lblWebSessionMatchFailed", String.valueOf(ex.getMessage()))));
        } finally {
            ui.playSolo(null);
        }
    }

    /** Gives the player the browser's name, avatar and sleeve, and the computer the puzzle's opponent name when it has one. */
    private void dress(final List<RegisteredPlayer> players, final RegisteredPlayer me, final Puzzle puzzle) {
        for (final RegisteredPlayer player : players) {
            final LobbyPlayer dressed;
            if (player == me) {
                dressed = GamePlayerUtil.getGuiPlayer(session.playerName(), session.avatarIndex(), NetplaySeat.storedIndex(FPref.UI_SLEEVES, 0), false);
                matchPlayer = dressed;
            } else {
                final String name = puzzle.getAIName() == null ? Localizer.getInstance().getMessage("lblAI") : puzzle.getAIName();
                dressed = GamePlayerUtil.createAiPlayer(name, NetplaySeat.storedIndex(FPref.UI_AVATARS, 1), NetplaySeat.storedIndex(FPref.UI_SLEEVES, 1));
            }
            player.setPlayer(dressed);
        }
    }
}
