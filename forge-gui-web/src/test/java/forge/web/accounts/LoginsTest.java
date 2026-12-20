package forge.web.accounts;

import forge.web.accounts.Accounts.Account;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class LoginsTest {
    // Fails if a login does not lead back to its account, or survives being logged out
    @Test
    public void loginLeadsToItsAccount() throws Exception {
        final Logins logins = new Logins(new Accounts(Files.createTempDirectory("forge-logins")));
        final Account ana = logins.accounts().create("Ana", "segredo1", false);
        final String key = logins.logIn("10.0.0.2", "Ana", "segredo1");
        Assert.assertNotNull(key);
        Assert.assertEquals(logins.account(key), ana);
        Assert.assertNull(logins.account(key + "x"));
        logins.logOut(key);
        Assert.assertNull(logins.account(key));
    }

    // Fails if logins are lost on a restart, or if the file holds the keys themselves, which would let anyone with a copy in
    @Test
    public void loginsLastAcrossRestartsAsHashes() throws Exception {
        final Path dir = Files.createTempDirectory("forge-logins");
        final Logins logins = new Logins(new Accounts(dir));
        final Account ana = logins.accounts().create("Ana", "segredo1", false);
        final String key = logins.logIn("10.0.0.2", "Ana", "segredo1");
        Assert.assertFalse(Files.readString(dir.resolve("logins.json"), StandardCharsets.UTF_8).contains(key));
        Assert.assertEquals(new Logins(new Accounts(dir)).account(key), ana);
    }

    // Fails if an address can keep guessing passwords at full speed, or if its wait holds up another address
    @Test
    public void slowsDownGuessing() throws Exception {
        final Logins logins = new Logins(new Accounts(Files.createTempDirectory("forge-logins")));
        logins.accounts().create("Ana", "segredo1", false);
        for (int i = 0; i < 5; i++) {
            Assert.assertNull(logins.logIn("10.0.0.9", "Ana", "errada" + i));
        }
        Assert.assertTrue(logins.waitMillis("10.0.0.9") > 0, "five wrong passwords did not make the address wait");
        Assert.assertNull(logins.logIn("10.0.0.9", "Ana", "segredo1"), "the right password got in while the address had to wait");
        Assert.assertNotNull(logins.logIn("10.0.0.2", "Ana", "segredo1"), "another address had to wait too");
    }

    // Fails if a removed account's login still lets the browser in, or a password change keeps its other logins
    @Test
    public void endsLoginsOfChangedAccounts() throws Exception {
        final Logins logins = new Logins(new Accounts(Files.createTempDirectory("forge-logins")));
        logins.accounts().create("Diogo", "segredo1", false);
        final Account ana = logins.accounts().create("Ana", "segredo1", false);
        final String phone = logins.logIn("10.0.0.2", "Ana", "segredo1");
        final String laptop = logins.logIn("10.0.0.3", "Ana", "segredo1");
        logins.logOutEverywhere(ana, laptop);
        Assert.assertNull(logins.account(phone));
        Assert.assertEquals(logins.account(laptop), ana);
        logins.accounts().remove(ana);
        Assert.assertNull(logins.account(laptop), "a removed account's login still worked");
    }
}
