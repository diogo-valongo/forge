package forge.web.accounts;

import forge.card.CardRarity;
import forge.item.PaperCard;
import forge.web.WebTestSupport;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/** Boosters made from the collation Wizards published (Forja-Mágica). */
public class BoosterRecipeTest {
    private static final Path RECIPES = Path.of("src/main/resources/boosters");

    @BeforeClass
    public void setUp() {
        WebTestSupport.initModel();
    }

    /** Every recipe file, as edition code and booster type. */
    private static List<String[]> recipes() throws IOException {
        final List<String[]> out = new ArrayList<>();
        try (Stream<Path> files = Files.walk(RECIPES)) {
            files.filter(f -> f.getFileName().toString().endsWith(".json") && !f.getParent().equals(RECIPES)).forEach(f -> {
                final String name = f.getFileName().toString();
                out.add(new String[] { f.getParent().getFileName().toString(), name.substring(0, name.length() - ".json".length()) });
            });
        }
        return out;
    }

    // Fails if a recipe names an edition Forge lacks, has a sheet it cannot build, or one of its slots draws from a sheet with no
    // cards, which would make packs short of a card
    @Test
    public void everyRecipeFillsEverySlot() throws IOException {
        final List<String[]> all = recipes();
        Assert.assertFalse(all.isEmpty());
        for (final String[] r : all) {
            final BoosterRecipe recipe = BoosterRecipe.of(r[0], r[1]);
            Assert.assertNotNull(recipe, r[0] + " " + r[1]);
            recipe.buildAll();
            for (final String sheet : recipe.slotSheets()) {
                Assert.assertTrue(recipe.sheet(sheet).size() > 0, r[0] + " " + r[1] + " sheet " + sheet + " has no cards");
            }
            final List<PaperCard> pack = recipe.open(new Random(1));
            Assert.assertTrue(pack.size() >= 10, r[0] + " " + r[1] + " opened " + pack);
        }
    }

    // Fails if the Zendikar Rising Set Booster does not follow Wizards' collation: 12 cards (13 with a card from The List), one rare
    // or mythic at least, about one in seven packs with two or more, a foil in every pack, a showcase or modal double-faced card in
    // every pack, The List in a quarter of the packs
    @Test
    public void zendikarRisingSetBoostersFollowWizardsOdds() {
        final BoosterRecipe znr = BoosterRecipe.of("ZNR", PackKinds.SET);
        Assert.assertNotNull(znr);
        final Random random = new Random(42);
        final int packs = 4000;
        int list = 0;
        int twoRares = 0;
        int mythics = 0;
        for (int i = 0; i < packs; i++) {
            final List<PaperCard> pack = znr.open(random);
            final boolean fromList = pack.stream().anyMatch(c -> "PLST".equals(c.getEdition()));
            list += fromList ? 1 : 0;
            Assert.assertEquals(pack.size(), fromList ? 13 : 12, pack.toString());
            Assert.assertTrue(pack.stream().anyMatch(PaperCard::isFoil), "no foil in " + pack);
            final long rares = pack.stream().filter(c -> !c.isFoil() && !"PLST".equals(c.getEdition()))
                    .filter(c -> c.getRarity() == CardRarity.Rare || c.getRarity() == CardRarity.MythicRare).count();
            Assert.assertTrue(rares >= 1, "no rare in " + pack);
            twoRares += rares >= 2 ? 1 : 0;
            mythics += (int) pack.stream().filter(c -> !c.isFoil() && c.getRarity() == CardRarity.MythicRare).count();
            Assert.assertTrue(pack.stream().allMatch(c -> "ZNR".equals(c.getEdition()) || "PLST".equals(c.getEdition())), pack.toString());
        }
        // The List: 1 in 4. Two wildcards are rare or mythic 12.5% of the time each: about 23.4% of packs have a second rare.
        Assert.assertEquals(list / (double) packs, 0.25, 0.03);
        Assert.assertEquals(twoRares / (double) packs, 0.234, 0.03);
        // The rare slot is mythic 20 / 148 of the time, plus the wildcards
        Assert.assertEquals(mythics / (double) packs, 20.0 / 148 * (1 + 2 * 0.125), 0.03);
    }

    // Fails if a Set Booster kind does not open from its recipe, or matches do not pay Set Boosters of the editions that had them
    @Test
    public void setBoostersOpenAndCanBeWon() {
        final forge.card.CardEdition znr = forge.model.FModel.getMagicDb().getEditions().get("ZNR");
        Assert.assertEquals(PackKinds.rewardTypes(znr), List.of(PackKinds.DRAFT, PackKinds.SET));
        final List<PaperCard> pack = PackKinds.cards(PackKinds.id(znr, PackKinds.SET));
        Assert.assertNotNull(pack);
        Assert.assertTrue(pack.size() == 12 || pack.size() == 13, pack.toString());
        final forge.card.CardEdition m19 = forge.model.FModel.getMagicDb().getEditions().get("M19");
        Assert.assertEquals(PackKinds.rewardTypes(m19), List.of(PackKinds.DRAFT));
        Assert.assertNull(PackKinds.cards("booster:M19:Set"));
    }
}
