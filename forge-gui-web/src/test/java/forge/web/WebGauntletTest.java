package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.game.Game;
import forge.game.player.Player;
import forge.gui.GuiBase;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.player.PlayerControllerHuman;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

/** Tests a constructed gauntlet played from a browser (Forja-Mágica), from its first round to its result. */
public class WebGauntletTest extends WebHubTest {
    @Override
    WebGuiBase gui() {
        return (WebGuiBase) GuiBase.getInterface();
    }

    @Override
    @AfterMethod(alwaysRun = true)
    public void disconnectBrowsers() {
        for (final TestBrowser browser : browsers) {
            sessions.onMessage(browser, TestBrowser.action("leave"));
        }
        onUi(() -> { });
        FModel.getPreferences().setPref(FPref.UI_MATCHES_PER_GAME, FPref.UI_MATCHES_PER_GAME.getDefault());
        super.disconnectBrowsers();
    }

    private Game game() {
        return sessions.hostLobby().getHostedMatch().getGame();
    }

    /** Makes the opponent concede and returns the result that the page shows. */
    private JsonObject win(final TestBrowser host) throws InterruptedException {
        awaitPriority(host);
        host.got.clear();
        for (final Player p : game().getPlayers()) {
            if (!(p.getController() instanceof PlayerControllerHuman)) {
                Assert.assertFalse(p.getName().isBlank(), "the opponent has no name");
                p.concede();
            }
        }
        sessions.onMessage(host, TestBrowser.action("ok"));
        return host.awaitMatching("limitedResult", r -> true, "the round's result never came");
    }

    // Fails if a won round does not lead to the next one, a restart is offered or changes a round that is already recorded, or the last win still promises a round
    @Test(timeOut = 180_000)
    public void aGauntletIsWonRoundByRound() throws Exception {
        FModel.getPreferences().setPref(FPref.UI_MATCHES_PER_GAME, "1");
        final TestBrowser host = connect("host");
        sessions.onMessage(host, TestBrowser.action("claimHost"));
        Assert.assertNotNull(host.awaitMatching("hello", h -> h.get("host").getAsBoolean()));
        sessions.onMessage(host, message("setName", "name", "Host"));
        sessions.onMessage(host, message("gauntletOpen", "commander", false));
        host.awaitMatching("hello", h -> "gauntlet".equals(h.get("screen").getAsString()), "the Gauntlet page never opened");
        // The gauntlet knows a deck only once its page has listed it, and a player can only pick from that list
        host.awaitNewest("gauntlets", "the Gauntlet page never listed the decks");
        sessions.onMessage(host, TestBrowser.action("decks"));
        final String deck = TestDecks.firstLegal(host.awaitDecks());
        final JsonArray kinds = new JsonArray();
        kinds.add("COLOR_DECK");
        kinds.add("THEME_DECK");
        final JsonObject quick = message("gauntletQuick", "deck", deck, "opponents", 2);
        quick.add("kinds", kinds);
        sessions.onMessage(host, quick);
        final JsonObject first = win(host);
        Assert.assertTrue(first.get("nextRound").getAsBoolean());
        Assert.assertFalse(first.get("restart").getAsBoolean());
        final Game played = game();
        sessions.onMessage(host, TestBrowser.action("gauntletRestart"));
        onUi(() -> { });
        Assert.assertSame(game(), played, "a recorded round was started again");
        sessions.onMessage(host, TestBrowser.action("gauntletNext"));
        awaitTrue(() -> sessions.hostLobby() != null && sessions.hostLobby().getHostedMatch() != null && game() != null && game() != played, "the second round never started");
        final JsonObject last = win(host);
        Assert.assertFalse(last.get("nextRound").getAsBoolean());
        Assert.assertEquals(last.get("round").getAsInt(), last.get("rounds").getAsInt());
        Assert.assertEquals(last.get("wins").getAsInt(), 2);
    }
}
