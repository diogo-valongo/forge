package forge.web.accounts;

import forge.deck.Deck;
import forge.model.FModel;
import forge.web.WebTestSupport;
import forge.web.accounts.Accounts.Account;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import java.nio.file.Files;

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
}
