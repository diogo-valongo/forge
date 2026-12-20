package forge.web.accounts;

import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.web.WebTestSupport;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;
import java.util.Random;

/** The packs a match pays (Forja-Mágica). */
public class RewardsTest {
    @BeforeClass
    public void setUp() {
        WebTestSupport.initModel();
    }

    // Fails if a match pays the wrong number of packs for its result, pays for a match conceded at once, or pays a pack Forge cannot open
    @Test
    public void aMatchPaysByResultAndLength() throws Exception {
        final Collection c = new Collection(Files.createTempDirectory("forge-web-rewards"));
        final Random random = new Random(7);
        final Rewards.Prize quick = Rewards.award(c, true, false, Rewards.MIN_TURNS - 1, random);
        Assert.assertTrue(quick.tooShort());
        Assert.assertEquals(c.packCount(), 0, "a match ended at once paid packs");

        Assert.assertEquals(Rewards.award(c, true, false, 12, random).count(), 2, "a win against the computer");
        Assert.assertEquals(Rewards.award(c, false, false, 12, random).count(), 1, "a loss against the computer");
        Assert.assertEquals(Rewards.award(c, true, true, 12, random).count(), 3, "a win against a friend");
        Assert.assertEquals(Rewards.award(c, false, true, 12, random).count(), 2, "a loss against a friend");
        Assert.assertEquals(c.packCount(), 8);
        for (final Map.Entry<String, Integer> e : c.packs().entrySet()) {
            Assert.assertNotNull(WebCollection.packCards(e.getKey()), "Forge cannot open the reward pack " + e.getKey());
        }
    }

    // Fails if a deck counts as the account's own while it uses a card the account lacks or more copies than it has, or if basic lands
    // must be owned
    @Test
    public void onlyADeckOfOwnedCardsPays() throws Exception {
        final Collection c = new Collection(Files.createTempDirectory("forge-web-owned"));
        final PaperCard bolt = FModel.getMagicDb().getCommonCards().getCard("Lightning Bolt");
        c.add(Collections.nCopies(3, bolt));
        final Deck deck = new Deck("Raios");
        deck.getMain().add(bolt, 3);
        deck.getMain().add(FModel.getMagicDb().getCommonCards().getCard("Mountain"), 17);
        Assert.assertTrue(Rewards.ownedOnly(deck, c), "three owned Bolts and free basic lands");
        deck.getOrCreate(DeckSection.Sideboard).add(bolt, 1);
        Assert.assertFalse(Rewards.ownedOnly(deck, c), "a fourth Bolt in the sideboard is not owned");
        deck.getOrCreate(DeckSection.Sideboard).clear();
        deck.getMain().add(FModel.getMagicDb().getCommonCards().getCard("Shock"), 1);
        Assert.assertFalse(Rewards.ownedOnly(deck, c), "a Shock the account does not have");
        Assert.assertFalse(Rewards.ownedOnly(null, c));
    }
}
