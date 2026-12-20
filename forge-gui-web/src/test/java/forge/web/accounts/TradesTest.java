package forge.web.accounts;

import forge.deck.Deck;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.util.storage.IStorage;
import forge.web.WebTestSupport;
import forge.web.accounts.Accounts.Account;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.util.Collections;
import java.util.List;

/** Trades between two accounts (Forja-Mágica). */
public class TradesTest {
    private Accounts accounts;
    private Account diogo;
    private Account ana;
    private PaperCard bolt;
    private PaperCard shock;
    private PaperCard bear;

    @BeforeClass
    public void setUp() throws Exception {
        WebTestSupport.initModel();
        accounts = new Accounts(Files.createTempDirectory("forge-web-trades"));
        diogo = accounts.create("Diogo", "segredo1", false);
        ana = accounts.create("Ana", "segredo2", false);
        bolt = FModel.getMagicDb().getCommonCards().getCard("Lightning Bolt", "M11");
        shock = FModel.getMagicDb().getCommonCards().getCard("Shock", "M19");
        bear = FModel.getMagicDb().getCommonCards().getCard("Grizzly Bears", "M10");
    }

    // Fails if an offer can ask for or give cards nobody owns, if accepting does not swap the cards and move the deck with its cards,
    // or if an accepted trade stays open
    @Test
    public void anAcceptedTradeSwapsCardsAndMovesTheDeck() throws Exception {
        final Collection mine = Collection.of(accounts, diogo);
        final Collection hers = Collection.of(accounts, ana);
        mine.add(Collections.nCopies(4, bolt));
        mine.add(Collections.nCopies(2, bear));
        hers.add(Collections.nCopies(3, shock));
        final Deck bears = new Deck("Ursos");
        bears.getMain().add(bear, 2);
        bears.getMain().add(FModel.getMagicDb().getCommonCards().getCard("Forest"), 18);
        AccountDecks.collectionFolder(accounts, diogo).add(bears);

        final Trades trades = new Trades(accounts);
        Assert.assertEquals(trades.offer(diogo, ana, List.of(new Trades.Line("Lightning Bolt", "M11", 5)), List.of(), List.of()),
                "lblWebTradeYouLack", "five Bolts were offered with four owned");
        Assert.assertEquals(trades.offer(diogo, ana, List.of(), List.of(new Trades.Line("Shock", "M19", 4)), List.of()),
                "lblWebTradeTheyLack", "four Shocks were asked of an account with three");
        Assert.assertNull(trades.offer(diogo, ana, List.of(new Trades.Line("Lightning Bolt", "M11", 2)),
                List.of(new Trades.Line("Shock", "M19", 3)), List.of("Ursos")));
        final String id = trades.of(ana).get(0).id();
        Assert.assertEquals(trades.accept(diogo, id), "lblWebTradeGone", "the account that made an offer accepted it");

        Assert.assertNull(trades.accept(ana, id));
        Assert.assertEquals(mine.cards().count(bolt), 2);
        Assert.assertEquals(mine.cards().count(shock), 3);
        Assert.assertEquals(mine.cards().count(bear), 0, "the deck's bears stayed with its giver");
        Assert.assertEquals(hers.cards().count(bolt), 2);
        Assert.assertEquals(hers.cards().count(shock), 0);
        Assert.assertEquals(hers.cards().count(bear), 2);
        final IStorage<Deck> herDecks = AccountDecks.collectionFolder(accounts, ana);
        Assert.assertNotNull(herDecks.get("Ursos"), "the deck did not reach its new owner");
        Assert.assertNull(AccountDecks.collectionFolder(accounts, diogo).get("Ursos"), "the deck stayed with its giver");
        Assert.assertTrue(trades.of(diogo).isEmpty(), "the accepted trade stayed open");
    }

    // Fails if a trade one side can no longer pay for goes through, or takes any card
    @Test(dependsOnMethods = "anAcceptedTradeSwapsCardsAndMovesTheDeck")
    public void aTradeNobodyCanPayForChangesNothing() throws Exception {
        final Collection mine = Collection.of(accounts, diogo);
        final Collection hers = Collection.of(accounts, ana);
        final Trades trades = new Trades(accounts);
        Assert.assertNull(trades.offer(diogo, ana, List.of(new Trades.Line("Lightning Bolt", "M11", 2)), List.of(), List.of()));
        final String id = trades.of(ana).get(0).id();
        mine.takeCards(List.of(bolt));
        Assert.assertEquals(trades.accept(ana, id), "lblWebTradeTheyLackNow");
        Assert.assertEquals(mine.cards().count(bolt), 1);
        Assert.assertEquals(hers.cards().count(bolt), 2);
        trades.drop(ana, id);
        Assert.assertTrue(trades.of(ana).isEmpty());
    }
}
