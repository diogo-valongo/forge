package forge.web.deck;

import forge.deck.DeckSection;
import forge.game.GameType;
import forge.item.PaperCard;
import forge.web.WebTestSupport;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;

public class DeckFileTest {
    @BeforeClass
    public void setUp() {
        WebTestSupport.initModel();
    }

    // Fails if a card unknown to Forge stops a deck file from being read, is dropped without being counted, is imported as a stand-in, or is dropped by the importer without a problem being reported
    @Test
    public void unknownCardsAreCountedAndMarked() {
        final String file = "[metadata]\nName=Mini\n[Main]\n4 Lightning Bolt|M10\n3 No Such Card Anywhere|M10\n";
        final DeckWorkspace.FileDeck saved = DeckWorkspace.readFile(file);
        Assert.assertEquals(saved.deck().getMain().countAll(), 4);
        Assert.assertEquals(saved.leftOut(), 3);

        final DeckImport.Read read = DeckImport.read(file, LegalityScope.of(GameType.Constructed, null));
        Assert.assertEquals(read.deck().getMain().countAll(), 4);
        Assert.assertEquals(read.notImported(), 1);
        Assert.assertEquals(read.lines().get(4).kind().name(), "problem");
        Assert.assertTrue(read.problems().stream().anyMatch(p -> p.line() == 4));
    }

    // Fails if a pasted list is treated as a deck file. It would then be saved without the importer reading it
    @Test
    public void plainListIsNotADeckFile() {
        Assert.assertNull(DeckWorkspace.readFile("4 Lightning Bolt\n20 Mountain\n"));
    }

    // Fails if the importer loses a card, its printing or its foil when it is given a deck file
    @Test
    public void importerReadsADeckFile() {
        final DeckImport.Read read = DeckImport.read("[metadata]\nName=Mini\n[Main]\n4 Lightning Bolt|M10\n3 Shock|M10|1\n"
                + "2 Forest|M10|[246]\n1 Counterspell+|7ED\n[Sideboard]\n2 Duress|M10|[96]\n", LegalityScope.of(GameType.Constructed, null));
        Assert.assertEquals(read.name(), "Mini");
        Assert.assertEquals(read.deck().getMain().countAll(), 10);
        Assert.assertEquals(read.deck().get(DeckSection.Sideboard).countAll(), 2);
        Assert.assertEquals(read.notImported(), 0);
        Assert.assertEquals(read.lines().stream().map(l -> l.kind().name()).toList().subList(0, 9),
                List.of("ignored", "heading", "heading", "read", "read", "read", "read", "heading", "read"));
        final PaperCard forest = read.deck().getMain().toFlatList().stream().filter(c -> c.getName().equals("Forest")).findFirst().orElseThrow();
        Assert.assertEquals(forest.getCollectorNumber(), "246");
        Assert.assertTrue(read.deck().getMain().toFlatList().stream().anyMatch(c -> c.getName().equals("Counterspell") && c.isFoil()));
    }

    // Fails if a deck file with a commander is saved with the Constructed decks, or a deck without one leaves the format it was added to
    @Test
    public void aCommanderFileGoesWithTheCommanderDecks() {
        final String cards = "[Commander]\n1 Krenko, Tin Street Kingpin\n[Main]\n99 Mountain\n";
        Assert.assertEquals(home(GameType.Constructed, "[metadata]\nName=K\n" + cards), GameType.Commander);
        Assert.assertEquals(home(GameType.Constructed, "[metadata]\nName=K\nDeck Type=Brawl\n" + cards), GameType.Brawl);
        Assert.assertEquals(home(GameType.Oathbreaker, "[metadata]\nName=K\n" + cards), GameType.Oathbreaker);
        Assert.assertEquals(home(GameType.Constructed, "[metadata]\nName=K\n[Main]\n60 Mountain\n"), GameType.Constructed);
    }

    // Fails if the importer does not notice a commander list, or takes an ordinary list for one
    @Test
    public void importerNoticesACommanderList() {
        Assert.assertEquals(better("Commander\n1 Krenko, Tin Street Kingpin\n\nDeck\n99 Mountain\n"), GameType.Commander);
        Assert.assertEquals(better("1 Krenko, Tin Street Kingpin\n1 Sol Ring\n98 Mountain\n"), GameType.Commander);
        Assert.assertNull(better("1 Krenko, Tin Street Kingpin\n2 Sol Ring\n97 Mountain\n"));
        Assert.assertNull(better("1 Krenko, Tin Street Kingpin\n59 Mountain\n"));
        final LegalityScope commander = LegalityScope.of(GameType.Commander, null);
        Assert.assertNull(DeckImport.betterFormat(DeckImport.read("1 Krenko, Tin Street Kingpin\n99 Mountain\n", commander).deck(), commander));
    }

    private static GameType home(final GameType asked, final String file) {
        return DeckStore.homeOf(asked, DeckWorkspace.readFile(file).deck());
    }

    private static GameType better(final String list) {
        final LegalityScope constructed = LegalityScope.of(GameType.Constructed, null);
        return DeckImport.betterFormat(DeckImport.read(list, constructed).deck(), constructed);
    }
}
