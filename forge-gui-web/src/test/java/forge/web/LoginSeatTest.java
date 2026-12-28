package forge.web;

import com.google.gson.JsonObject;
import forge.web.accounts.Accounts;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Logins;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;

/** A player who logs in gets the start page's menu instead of waiting for a table (Forja-Mágica). */
public class LoginSeatTest extends WebHubTest {
    private Logins logins;

    /** A logged-in host plays with its account's decks, which must not be left in use for the tests after this class. */
    @AfterClass(alwaysRun = true)
    public void backToUsersDecks() {
        forge.model.FModel.useDecks(null);
    }

    @BeforeClass(dependsOnMethods = "startSessions")
    public void useOwnAccounts() throws Exception {
        logins = new Logins(new Accounts(Files.createTempDirectory("forge-login-seat")));
        sessions.useLogins(logins);
        logins.accounts().create("Diogo", "segredo1", false);
        logins.accounts().create("Ana", "segredo2", false);
    }

    private TestBrowser connectAs(final String id, final boolean local, final String account) {
        final TestBrowser browser = new TestBrowser();
        browsers.add(browser);
        final Account a = logins.accounts().byName(account);
        sessions.connected(browser, id, local, new Logins.Who(a, logins.newLogin(a)));
        return browser;
    }

    // Fails if logging in on the server's machine leaves the owner waiting while Forge's own window holds the seat, or if a friend
    // logging in from elsewhere takes the seat from the owner
    @Test
    public void loginOnThisMachineGetsTheMenu() throws Exception {
        final TestBrowser window = connect("host");
        send(window, message("setName", "name", "Mesa"));
        send(window, message("claimHost"));
        Assert.assertTrue(window.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "Forge's window never became host").get("host").getAsBoolean());

        final TestBrowser diogo = connectAs("diogo", true, "Diogo");
        final JsonObject hello = diogo.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "the owner's login did not get the menu");
        Assert.assertEquals(hello.get("playerName").getAsString(), "Diogo");
        window.awaitNewest("hello", h -> !h.get("host").getAsBoolean(), "Forge's window was not told it gave up the seat");

        final TestBrowser ana = connectAs("ana", false, "Ana");
        final JsonObject anaHello = ana.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "the friend's login did not get a menu of its own");
        Assert.assertFalse(anaHello.get("main").getAsBoolean(), "a friend took the owner's seat");
        Assert.assertTrue(diogo.hello.get("main").getAsBoolean(), "the owner lost the seat to a friend");
    }
}
