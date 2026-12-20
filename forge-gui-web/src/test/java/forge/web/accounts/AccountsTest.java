package forge.web.accounts;

import forge.web.accounts.Accounts.Account;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public class AccountsTest {
    private static Path freshDir() throws Exception {
        return Files.createTempDirectory("forge-accounts");
    }

    // Fails if a right password is refused, a wrong one or an unknown name is let in, or a name's case matters
    @Test
    public void checksPasswords() throws Exception {
        final Accounts accounts = new Accounts(freshDir());
        final Account ana = accounts.create("Ana", "segredo1", false);
        Assert.assertEquals(accounts.check("Ana", "segredo1"), ana);
        Assert.assertEquals(accounts.check(" ana ", "segredo1"), ana);
        Assert.assertNull(accounts.check("Ana", "segredo2"));
        Assert.assertNull(accounts.check("Bia", "segredo1"));
        Assert.assertNull(accounts.check("Ana", null));
    }

    // Fails if the first account is not an admin, so nobody could manage the others from another machine
    @Test
    public void firstAccountIsAdmin() throws Exception {
        final Accounts accounts = new Accounts(freshDir());
        Assert.assertTrue(accounts.create("Diogo", "segredo1", false).admin());
        Assert.assertFalse(accounts.create("Ana", "segredo1", false).admin());
    }

    // Fails if accounts are not read back after a restart, if a password is stored as typed, or if an account gets no data folder
    @Test
    public void keepsAccountsOnDisk() throws Exception {
        final Path dir = freshDir();
        final Account ana = new Accounts(dir).create("Ana", "segredo1", false);
        final String file = Files.readString(dir.resolve("accounts.json"), StandardCharsets.UTF_8);
        Assert.assertFalse(file.contains("segredo1"), "the password was stored as typed");
        final Accounts again = new Accounts(dir);
        Assert.assertEquals(again.check("Ana", "segredo1"), ana);
        Assert.assertTrue(Files.isDirectory(again.dataDir(ana)));
    }

    // Fails if two accounts can share a name, or a short password or empty name is taken
    @Test
    public void refusesBadNamesAndPasswords() throws Exception {
        final Accounts accounts = new Accounts(freshDir());
        accounts.create("Ana", "segredo1", false);
        Assert.assertEquals(expectRefusal(() -> accounts.create("ANA", "segredo1", false)), "lblWebAccountNameTaken");
        Assert.assertEquals(expectRefusal(() -> accounts.create("  ", "segredo1", false)), "lblWebAccountNameEmpty");
        Assert.assertEquals(expectRefusal(() -> accounts.create("Bia", "123", false)), "lblWebAccountPasswordShort");
        Assert.assertEquals(expectRefusal(() -> accounts.create("x".repeat(Accounts.MAX_NAME + 1), "segredo1", false)), "lblWebAccountNameBad");
    }

    // Fails if a new password does not replace the old one
    @Test
    public void changesPasswords() throws Exception {
        final Accounts accounts = new Accounts(freshDir());
        final Account ana = accounts.create("Ana", "segredo1", false);
        accounts.setPassword(ana, "outra-senha");
        Assert.assertNull(accounts.check("Ana", "segredo1"));
        Assert.assertEquals(accounts.check("Ana", "outra-senha"), ana);
    }

    // Fails if the last admin can be removed or demoted, which would leave nobody to manage accounts from afar
    @Test
    public void keepsOneAdmin() throws Exception {
        final Accounts accounts = new Accounts(freshDir());
        final Account diogo = accounts.create("Diogo", "segredo1", false);
        final Account ana = accounts.create("Ana", "segredo1", false);
        Assert.assertEquals(expectRefusal(() -> accounts.remove(diogo)), "lblWebAccountLastAdmin");
        Assert.assertEquals(expectRefusal(() -> accounts.setAdmin(diogo, false)), "lblWebAccountLastAdmin");
        accounts.setAdmin(ana, true);
        accounts.setAdmin(diogo, false);
        accounts.remove(diogo);
        Assert.assertNull(accounts.byName("Diogo"));
        Assert.assertTrue(Files.isDirectory(accounts.dataDir(diogo)), "a removed account's data was deleted");
    }

    private interface Change {
        void run() throws Exception;
    }

    private static String expectRefusal(final Change change) throws Exception {
        try {
            change.run();
        } catch (final IllegalArgumentException e) {
            return e.getMessage();
        }
        throw new AssertionError("the change was allowed");
    }
}
