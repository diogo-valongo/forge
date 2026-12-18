package forge.web.rogue;

import forge.game.GameView;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.net.server.FServerManager;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.gamemodes.rogue.RogueRun;
import forge.gamemodes.rogue.RogueWinLoseController;
import forge.gamemodes.rogue.flow.RogueDecisions.RogueMatch;
import forge.gamemodes.rogue.flow.RogueFlow;
import forge.gui.GuiBase;
import forge.gui.UiCommand;
import forge.gui.interfaces.IButton;
import forge.gui.interfaces.IWinLoseView;
import forge.item.PaperCard;
import forge.localinstance.skin.FSkinProp;
import forge.util.IHasForgeLog;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.Playing;
import forge.web.WebSession.RoguePage;
import forge.web.WebSession.Stage;
import forge.web.match.NetplaySeat;
import forge.web.match.WebGuiGame;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * A run's battles on the web (Forja-Mágica). The flow asks for the match on its own thread; the match is started on the host UI
 * thread at the browser's own table, as the Quest and Conquest pages start theirs. When the player leaves the match, the flow
 * gives the rewards or ends the run, and asks its questions on the page.
 */
final class RogueBattles implements IHasForgeLog {
    /** A battle's match. over is the game once it has ended, and walkout what a match left before its end comes to. */
    private static final class Fight {
        private final HostedMatch hosted;
        private volatile GameView over;
        private volatile RogueWinLoseController walkout;

        Fight(final HostedMatch hosted) {
            this.hosted = hosted;
        }
    }

    private final WebRogue rogue;
    private final WebSession session;
    private final WebGuiBase ui;
    private final NetplaySeat local;
    private final WebRogueDecisions decisions;
    private volatile Fight playing;

    RogueBattles(final WebRogue rogue, final WebSession session, final WebGuiBase ui, final NetplaySeat local, final WebRogueDecisions decisions) {
        this.rogue = rogue;
        this.session = session;
        this.ui = ui;
        this.local = local;
        this.decisions = decisions;
    }

    /** On the flow thread: posts the match to the host UI thread and returns once it has started. A failure is thrown here. */
    void start(final RogueMatch match) {
        final CompletableFuture<Void> started = new CompletableFuture<>();
        ui.invokeInEdtLater(() -> {
            try {
                startOnUi(match);
                started.complete(null);
            } catch (final RuntimeException ex) {
                started.completeExceptionally(ex);
            }
        });
        started.join();
    }

    private void startOnUi(final RogueMatch match) {
        final Stage from = session.stage();
        if (!session.hosting() || !(from instanceof RoguePage page) || playing != null) {
            throw new IllegalStateException("the Rogue Commander page is not open");
        }
        final Playing stage = new Playing(new WebGuiGame(session.settings()), false, false, page);
        if (!session.move(from, stage)) {
            stage.gui().close();
            throw new IllegalStateException("the page changed");
        }
        session.attach(stage.gui());
        try {
            final ServerGameLobby table = local.openAlone(session.playerName(), stage.gui());
            final int seat = local.webSeat();
            ui.playSolo(new WebGuiBase.SoloTable(() -> FServerManager.getInstance().getGui(seat), (hosted, rules, players, human, begin) -> {
                final Fight fight = new Fight(hosted);
                playing = fight;
                hosted.setEndGameHook(() -> {
                    match.recordPublicCards().accept(hosted);
                    fight.over = hosted.getGameView();
                });
                begin.run();
                table.adopt(hosted, Map.of(human, table.getSlot(seat)));
            }));
            final HostedMatch hosted = GuiBase.getInterface().hostMatch();
            match.run().setHostedMatch(hosted);
            hosted.startMatch(match.rules(), match.variants(), match.players(), match.human(), GuiBase.getInterface().getNewGuiGame());
            if (playing == null) {
                throw new IllegalStateException("the battle did not start");
            }
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not start the Rogue Commander battle");
            playing = null;
            match.run().setHostedMatch(null);
            local.endMatch();
            session.move(stage, page);
            throw ex;
        } finally {
            ui.playSolo(null);
        }
    }

    /**
     * The player is about to leave the battle's match. Called before the match is ended: ending a game that is not over names a
     * winner, and the result reads who won when it is built. A battle walked out of is lost.
     */
    void leaving(final RogueFlow flow) {
        final Fight fight = playing;
        final RogueRun run = flow.run();
        if (fight != null && fight.over == null && run != null) {
            fight.walkout = new RogueWinLoseController(fight.hosted.getGameView(), new View(), run, decisions);
        }
    }

    /** The player left the battle's match and the page is open again. The rewards, or the run's end, follow on the flow thread. */
    void leftMatch(final RogueFlow flow) {
        final Fight fight = playing;
        playing = null;
        if (fight == null) {
            rogue.push();
            return;
        }
        rogue.queue(() -> {
            final RogueWinLoseController result;
            if (fight.walkout != null) {
                result = fight.walkout;
                try {
                    result.showRewards();
                } finally {
                    // Puts the player's own name and avatar back, as the flow does after a match it saw end
                    flow.setRun(flow.run());
                }
            } else {
                result = flow.matchOver(fight.over, new View());
            }
            if (result.hasFailedRun()) {
                // Desktop and mobile say so on the match's own result screen, which the browser has already left
                decisions.showMessage(flow.resultTitle(result), WebRogue.text("lblWebRogueRunLost"));
            }
            boolean endless = false;
            if (flow.offersEnding(result)) {
                endless = decisions.askEnding(flow.resultTitle(result), RogueMetaProgress.getInstance().isEndlessModeUnlocked());
            }
            flow.resultLeft(result, endless);
        });
    }

    /** The result screen's messages become questions on the page; the reward script runs inline on the flow thread. */
    private final class View implements IWinLoseView<IButton> {
        private final Button proceed = new Button();
        private final Button restart = new Button();
        private final Button quit = new Button();

        @Override public IButton getBtnContinue() { return proceed; }
        @Override public IButton getBtnRestart() { return restart; }
        @Override public IButton getBtnQuit() { return quit; }
        @Override public void hide() { }
        @Override public void showRewards(final Runnable runnable) { runnable.run(); }
        @Override public void showCards(final String title, final List<PaperCard> cards) { decisions.showCards(title, cards); }
        @Override public void showMessage(final String message, final String title, final FSkinProp icon) { decisions.showMessage(title, message); }
    }

    private static final class Button implements IButton {
        private boolean visible;
        private String text = "";

        @Override public boolean isSelected() { return false; }
        @Override public void setSelected(final boolean b0) { }
        @Override public boolean requestFocusInWindow() { return false; }
        @Override public void setCommand(final UiCommand command0) { }
        @Override public void setImage(final FSkinProp color) { }
        @Override public void setTextColor(final int r, final int g, final int b) { }
        @Override public boolean isEnabled() { return true; }
        @Override public void setEnabled(final boolean b0) { }
        @Override public boolean isVisible() { return visible; }
        @Override public void setVisible(final boolean b0) { visible = b0; }
        @Override public String getText() { return text; }
        @Override public void setText(final String text0) { text = text0; }
        @Override public void setToolTipText(final String s0) { }
        @Override public String getToolTipText() { return ""; }
    }
}
