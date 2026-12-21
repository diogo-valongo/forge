package forge.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.web.accounts.Accounts;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Logins;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;

/** Sessions of browsers logged in to accounts, and the account commands (Forja-Mágica). */
public class WebAccountsTest extends WebHubTest {
    private Logins logins;

    /** A logged-in host plays with its account's decks, which must not be left in use for the tests after this class. */
    @AfterClass(alwaysRun = true)
    public void backToUsersDecks() {
        forge.model.FModel.useDecks(null);
    }

    @BeforeClass(dependsOnMethods = "startSessions")
    public void useOwnAccounts() throws Exception {
        logins = new Logins(new Accounts(Files.createTempDirectory("forge-web-accounts")));
        sessions.useLogins(logins);
        logins.accounts().create("Diogo", "segredo1", false);
        logins.accounts().create("Ana", "segredo2", false);
    }

    private TestBrowser connectAs(final String id, final String account) {
        final TestBrowser browser = new TestBrowser();
        browsers.add(browser);
        final Account a = logins.accounts().byName(account);
        final String key = logins.newLogin(a);
        sessions.connected(browser, id, false, new Logins.Who(a, key));
        return browser;
    }

    private static boolean names(final JsonObject accounts, final String name) {
        for (final JsonElement row : accounts.getAsJsonArray("accounts")) {
            if (row.getAsJsonObject().get("name").getAsString().equals(name)) {
                return true;
            }
        }
        return false;
    }

    // Fails if a logged-in browser is not named after its account, or is told it may manage accounts when it may not
    @Test
    public void loggedInBrowserPlaysUnderItsAccount() throws Exception {
        final TestBrowser ana = connectAs("ana-phone", "Ana");
        final JsonObject hello = ana.awaitNewest("hello", "the browser was never greeted");
        Assert.assertEquals(hello.get("playerName").getAsString(), "Ana");
        Assert.assertEquals(hello.get("account").getAsString(), "Ana");
        Assert.assertFalse(hello.get("manageAccounts").getAsBoolean(), "an account that is not an admin may manage accounts");
        send(ana, message("setName", "name", "Beatriz"));
        ana.awaitMatching("error", e -> true, "a logged-in player took another name");
    }

    // Fails if a browser without a login can play under an account's name
    @Test
    public void accountNamesAreReserved() throws Exception {
        final TestBrowser stranger = connect("stranger");
        send(stranger, message("setName", "name", "ana"));
        stranger.awaitMatching("error", e -> true, "a browser without a login took an account's name");
    }

    // Fails if an account that is not an admin can make accounts, or an admin cannot
    @Test
    public void onlyAdminsManageAccounts() throws Exception {
        final TestBrowser ana = connectAs("ana-laptop", "Ana");
        send(ana, message("accountCreate", "name", "Carla", "password", "segredo3", "admin", false));
        ana.awaitMatching("error", e -> true, "an account that is not an admin was not refused");
        Assert.assertNull(logins.accounts().byName("Carla"));

        final TestBrowser diogo = connectAs("diogo", "Diogo");
        Assert.assertTrue(diogo.awaitNewest("hello", "the admin was never greeted").get("manageAccounts").getAsBoolean());
        send(diogo, message("accountCreate", "name", "Carla", "password", "segredo3", "admin", false));
        final JsonObject list = diogo.awaitMatching("accounts", a -> names(a, "Carla"), "the new account was not listed");
        Assert.assertTrue(names(list, "Ana"));
        Assert.assertNotNull(logins.accounts().check("Carla", "segredo3"));
    }

    // Fails if a player can change their password without the current one, or a change keeps the old password working
    @Test
    public void playerChangesOwnPassword() throws Exception {
        logins.accounts().create("Duda", "segredo4", false);
        final TestBrowser duda = connectAs("duda", "Duda");
        send(duda, message("accountPassword", "current", "errada", "password", "nova-senha"));
        duda.awaitMatching("error", e -> true, "a wrong current password was not refused");
        send(duda, message("accountPassword", "current", "segredo4", "password", "nova-senha"));
        duda.awaitMatching("notice", n -> true, "the change was not confirmed");
        Assert.assertNull(logins.accounts().check("Duda", "segredo4"));
        Assert.assertNotNull(logins.accounts().check("Duda", "nova-senha"));
    }
}
