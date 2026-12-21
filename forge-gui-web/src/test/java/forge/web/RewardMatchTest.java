package forge.web;

import forge.deck.Deck;
import forge.game.Game;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.game.player.GameLossReason;
import forge.game.player.Player;
import forge.web.accounts.Collection;
import forge.web.accounts.Rewards;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** A real match against the computer pays its packs when it ends (Forja-Mágica). */
public class RewardMatchTest {
    @BeforeClass
    public void setUp() {
        WebTestSupport.initModel();
    }

    // Fails if the end of a real match is not seen as the web seat's win against the computer, or if a match the computer concedes on
    // its first turn pays packs (Rewards.MIN_TURNS keeps quick concessions from farming them; RewardsTest checks what longer matches pay)
    @Test(timeOut = 240_000)
    public void aMatchConcededAtOnceIsAWinThatPaysNothing() throws Exception {
        final Deck red = TestDecks.of("Red", "Mountain", 24, "Raging Goblin", 36);
        final Collection mine = new Collection(Files.createTempDirectory("forge-web-reward-match"));
        final AtomicReference<Rewards.Prize> paid = new AtomicReference<>();
        // One game a match, so the computer's concession ends the match
        final String games = FModel.getPreferences().getPref(FPref.UI_MATCHES_PER_GAME);
        FModel.getPreferences().setPref(FPref.UI_MATCHES_PER_GAME, "1");
        try {
        TestMatch.play(red, red, gui -> TestBrowser.held(gui, 0), (local, gui, browser) -> {
            final Rewards.MatchWatch watch = new Rewards.MatchWatch(true);
            gui.onGameOver(() -> {
                final Rewards.Prize prize = watch.gameOver(gui.getGameView(), gui.getLocalPlayers(), mine);
                if (prize != null) {
                    paid.set(prize);
                }
            });
            Assert.assertTrue(browser.atOwnMain.await(120, TimeUnit.SECONDS), "the web seat never reached its main phase");
            final Game played = local.hostedMatch().getGame();
            final boolean webFirst = WebTestSupport.isWebSeat(played.getPlayers().get(0));
            // The computer concedes in the first turn, which ends the game with the web seat's win
            final Player computer = played.getPlayers().get(webFirst ? 1 : 0);
            played.getAction().invoke(() -> {
                computer.loseConditionMet(GameLossReason.Conceded, null);
                played.getAction().checkGameOverCondition();
            });
            browser.release();
            Assert.assertTrue(browser.gameOver.await(120, TimeUnit.SECONDS), "the game did not end");
            for (int i = 0; i < 200 && paid.get() == null; i++) {
                Thread.sleep(50);
            }
        });
        } finally {
            FModel.getPreferences().setPref(FPref.UI_MATCHES_PER_GAME, games);
        }
        final Rewards.Prize prize = paid.get();
        Assert.assertNotNull(prize, "the match paid nothing");
        Assert.assertTrue(prize.won(), "the web seat's win counted as a loss");
        Assert.assertFalse(prize.pvp(), "a match against the computer counted as one against a friend");
        Assert.assertTrue(prize.tooShort(), "a match conceded in the first turn was not too short");
        Assert.assertEquals(mine.packCount(), 0, "a match conceded in the first turn paid packs");
    }
}
