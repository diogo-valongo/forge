package forge.web.accounts;

import forge.deck.Deck;
import forge.model.FModel;
import forge.web.WebTestSupport;
import forge.web.accounts.Accounts.Account;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;

public class AccountDecksTest {
    @AfterMethod(alwaysRun = true)
    public void backToUsersDecks() {
        FModel.useDecks(null);
    }

    // Fails if one account's deck shows up in another's list or the user's, or is lost when the account comes back
    @Test
    public void eachAccountHasItsOwnDecks() throws Exception {
        WebTestSupport.initModel();
        final Accounts accounts = new Accounts(Files.createTempDirectory("forge-account-decks"));
        accounts.create("Diogo", "segredo1", false);
        final Account ana = accounts.create("Ana", "segredo2", false);
        final Account bia = accounts.create("Bia", "segredo3", false);

        AccountDecks.use(accounts, ana);
        FModel.getDecks().getConstructed().add(new Deck("Deck da Ana"));
        Assert.assertTrue(Files.isRegularFile(AccountDecks.dir(accounts, ana).resolve("constructed").resolve("Deck da Ana.dck")),
                "the deck was not saved in the account's folder");

        AccountDecks.use(accounts, bia);
        Assert.assertFalse(FModel.getDecks().getConstructed().contains("Deck da Ana"), "another account saw the deck");
        AccountDecks.use(accounts, null);
        Assert.assertFalse(FModel.getDecks().getConstructed().contains("Deck da Ana"), "the user's decks got the account's deck");
        AccountDecks.use(accounts, ana);
        Assert.assertTrue(FModel.getDecks().getConstructed().contains("Deck da Ana"), "the account lost its deck");
    }

    // Fails if a deck file put in the user's folder never reaches the owner's account, or a deck the owner deleted comes back
    @Test
    public void newFilesReachTheAccountOnce() throws Exception {
        final Path user = Files.createTempDirectory("forge-user-decks");
        final Path old = Files.createDirectories(user.resolve("constructed")).resolve("Old.dck");
        Files.writeString(old, "old");
        Thread.sleep(50);
        // An account made before the list of copied decks was kept, whose copy of the old deck was deleted
        final Path account = Files.createTempDirectory("forge-account");
        Thread.sleep(50);
        final Path krenko = Files.createDirectories(user.resolve("commander")).resolve("Krenko.dck");
        Files.writeString(krenko, "krenko");

        AccountDecks.takeNew(user, account);
        final Path copy = account.resolve("commander").resolve("Krenko.dck");
        Assert.assertEquals(Files.readString(copy), "krenko");
        Assert.assertFalse(Files.exists(account.resolve("constructed").resolve("Old.dck")), "a deck deleted before came back");

        Files.delete(copy);
        AccountDecks.takeNew(user, account);
        Assert.assertFalse(Files.exists(copy), "a deleted deck came back");

        Files.writeString(user.resolve("commander").resolve("Savra.dck"), "savra");
        AccountDecks.takeNew(user, account);
        Assert.assertTrue(Files.exists(account.resolve("commander").resolve("Savra.dck")), "a later deck was not copied");
    }
}
