package forge.web.accounts;

import forge.card.CardEdition;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.web.WebTestSupport;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;

/** The kinds of pack a collection keeps (Forja-Mágica). */
public class PackKindsTest {
    @BeforeClass
    public void setUp() {
        WebTestSupport.initModel();
    }

    // Fails if a plain booster of an edition with a Collector Booster can open as the Collector Booster, or if a typed kind does not
    // open its own booster
    @Test
    public void aKindOpensItsOwnBooster() {
        final CardEdition stx = FModel.getMagicDb().getEditions().get("STX");
        Assert.assertEquals(PackKinds.id(stx, PackKinds.DRAFT), "booster:STX");
        Assert.assertEquals(PackKinds.id(stx, "Collector"), "booster:STX:Collector");
        for (int i = 0; i < 20; i++) {
            final List<PaperCard> draft = PackKinds.cards("booster:STX");
            Assert.assertNotNull(draft);
            Assert.assertTrue(draft.stream().noneMatch(c -> "STA".equals(c.getEdition()) && c.isFoil()),
                    "a Strixhaven draft booster opened as its Collector Booster: " + draft);
        }
        final List<PaperCard> collector = PackKinds.cards("booster:STX:Collector");
        Assert.assertNotNull(collector, "the Strixhaven Collector Booster did not open");
        Assert.assertTrue(collector.stream().filter(PaperCard::isFoil).count() >= 10, "a Collector Booster is mostly foil: " + collector);
        Assert.assertNull(PackKinds.cards("booster:STX:Nonsense"));
        Assert.assertNull(PackKinds.cards("booster:NOPE"));
    }
}
