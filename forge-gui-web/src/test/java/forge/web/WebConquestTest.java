package forge.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.gamemodes.planarconquest.ConquestData;
import forge.item.PaperCard;
import forge.gui.GuiBase;
import forge.localinstance.properties.ForgeConstants;
import forge.model.FModel;
import forge.util.FileUtil;
import forge.web.conquest.WebConquest;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Tests the Planar Conquest page driven from a browser (Forja-Mágica). A conquest is started, picked, renamed and deleted through the session's messages. */
public class WebConquestTest extends WebHubTest {
    private final List<String> made = new ArrayList<>();

    /** Conquest reads and changes run as the installed GUI's background tasks. */
    @Override
    WebGuiBase gui() {
        return (WebGuiBase) GuiBase.getInterface();
    }

    @Override
    void afterDisconnecting() {
        // Under the conquests' lock: a page the last test asked for may still be read
        synchronized (WebConquest.LOCK) {
            FModel.getConquest().setModel(null);
        }
        for (final String name : made) {
            FileUtil.deleteDirectory(folder(name));
        }
        made.clear();
    }

    private static File folder(final String name) {
        return new File(ForgeConstants.CONQUEST_SAVE_DIR, name.replace(' ', '_'));
    }

    private String name() {
        final String name = "Conquest test " + UUID.randomUUID().toString().substring(0, 8);
        made.add(name);
        return name;
    }

    /** Connects the host and opens the Conquest page. */
    private TestBrowser host() throws InterruptedException {
        final TestBrowser host = connect("host");
        sessions.onMessage(host, TestBrowser.action("claimHost"));
        Assert.assertNotNull(host.awaitMatching("hello", h -> h.get("host").getAsBoolean()));
        sessions.onMessage(host, message("setName", "name", "Host"));
        sessions.onMessage(host, TestBrowser.action("conquestOpen"));
        host.awaitMatching("hello", h -> "conquest".equals(h.get("screen").getAsString()), "the Conquest page never opened");
        host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        return host;
    }

    private static String current(final JsonObject page) {
        final JsonElement current = page.get("current");
        return current == null || current.isJsonNull() ? null : current.getAsJsonObject().get("name").getAsString();
    }

    private static boolean lists(final JsonObject page, final String name) {
        for (final JsonElement row : page.getAsJsonArray("saved")) {
            if (name.equals(row.getAsJsonObject().get("name").getAsString())) {
                return true;
            }
        }
        return false;
    }

    private JsonObject choices(final TestBrowser host, final String plane, final String commander) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, commander == null ? message("conquestChoices", "plane", plane)
                : message("conquestChoices", "plane", plane, "commander", commander));
        return host.awaitMatching("conquestChoices", c -> true, "the choices were never sent");
    }

    /** Starts a conquest on the first plane with its first commander and that commander's first planeswalker. */
    private JsonObject start(final TestBrowser host, final String name) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestOpen"));
        final JsonObject page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        final String plane = page.getAsJsonArray("planes").get(0).getAsJsonObject().get("name").getAsString();
        final String commander = choices(host, plane, null).getAsJsonArray("commanders").get(0).getAsJsonObject().get("name").getAsString();
        final JsonObject withWalkers = choices(host, plane, commander);
        Assert.assertEquals(withWalkers.get("commander").getAsString(), commander);
        final String planeswalker = withWalkers.getAsJsonArray("planeswalkers").get(0).getAsJsonObject().get("name").getAsString();
        host.got.clear();
        sessions.onMessage(host, message("conquestNew", "name", name, "plane", plane, "commander", commander, "planeswalker", planeswalker));
        return host.awaitMatching("conquests", q -> q.get("made").getAsBoolean(), "the new conquest was never reported");
    }

    // Fails if a new conquest is not saved with its starting deck, not listed, or not made the current conquest
    @Test(timeOut = 180_000)
    public void aNewConquestIsSavedAndBecomesCurrent() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        final JsonObject page = start(host, name);
        Assert.assertEquals(current(page), name);
        Assert.assertTrue(lists(page, name), "the new conquest is not among the saved conquests");
        Assert.assertTrue(new File(folder(name), "data.xml").isFile(), "the new conquest was not saved");
        final JsonObject standing = page.getAsJsonObject("current");
        Assert.assertTrue(standing.get("cards").getAsInt() > 2, "the starting deck's cards were not unlocked");
        Assert.assertEquals(standing.get("planes").getAsInt(), 1);
        Assert.assertEquals(standing.get("conquered").getAsInt(), 0);
        // The mobile app reads the same folder: the conquest loads from disk with its commander and the commander's deck
        synchronized (WebConquest.LOCK) {
            final ConquestData read = new ConquestData(folder(name));
            Assert.assertEquals(read.getSelectedCommander().getCard().getName(), standing.getAsJsonObject("commander").get("name").getAsString());
            Assert.assertEquals(read.getPlaneswalker().getName(), standing.getAsJsonObject("planeswalker").get("name").getAsString());
            final File[] decks = new File(folder(name), "decks").listFiles();
            Assert.assertTrue(decks != null && decks.length == 1, "the starting deck was not saved");
        }
    }

    // Fails if a conquest can start with a commander of another plane, a planeswalker that does not go with the commander,
    // a taken name or no name
    @Test(timeOut = 180_000)
    public void aNewConquestTakesOnlyTheChoicesItWasOffered() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, name);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestOpen"));
        final JsonObject page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        final String plane = page.getAsJsonArray("planes").get(0).getAsJsonObject().get("name").getAsString();
        final String commander = choices(host, plane, null).getAsJsonArray("commanders").get(0).getAsJsonObject().get("name").getAsString();
        final String planeswalker = choices(host, plane, commander).getAsJsonArray("planeswalkers").get(0).getAsJsonObject().get("name").getAsString();
        final String other = name();
        for (final JsonObject bad : List.of(
                message("conquestNew", "name", name.toUpperCase(), "plane", plane, "commander", commander, "planeswalker", planeswalker),
                message("conquestNew", "name", "  ", "plane", plane, "commander", commander, "planeswalker", planeswalker),
                message("conquestNew", "name", other, "plane", "No such plane", "commander", commander, "planeswalker", planeswalker),
                message("conquestNew", "name", other, "plane", plane, "commander", "Black Lotus", "planeswalker", planeswalker),
                message("conquestNew", "name", other, "plane", plane, "commander", commander, "planeswalker", commander))) {
            host.got.clear();
            sessions.onMessage(host, bad);
            host.awaitMatching("error", e -> true, "a conquest that should be refused was not: " + bad);
            final JsonObject after = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
            Assert.assertFalse(after.get("made").getAsBoolean());
            Assert.assertFalse(lists(after, other), "a refused conquest was made");
        }
        Assert.assertFalse(folder(other).exists(), "a refused conquest left a folder");
    }

    private static JsonObject commanderRow(final JsonObject page, final String name) {
        for (final JsonElement row : page.getAsJsonArray("commanders")) {
            if (name.equals(row.getAsJsonObject().get("name").getAsString())) {
                return row.getAsJsonObject();
            }
        }
        throw new AssertionError("the commander " + name + " is not listed");
    }

    /** The saved deck of a commander, once its main deck holds this many cards. */
    private static Deck deckWith(final String commander, final int cards) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            synchronized (WebConquest.LOCK) {
                final Deck deck = FModel.getConquest().getDecks().get(commander);
                if (deck != null && deck.getMain().countAll() == cards) {
                    return deck;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the commander's deck never had " + cards + " cards");
    }

    // Fails if a commander's deck is not edited from the conquest's own cards, can lose its commander, or saves the conquest's
    // unused cards as a sideboard, or if the conquests can be changed under the open editor
    @Test(timeOut = 180_000)
    public void aCommandersDeckIsEditedFromTheConquestsCards() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        final JsonObject page = start(host, name);
        final String commander = page.getAsJsonObject("current").getAsJsonObject("commander").get("name").getAsString();
        final JsonObject row = commanderRow(page, commander);
        Assert.assertTrue(row.get("selected").getAsBoolean(), "the starting commander is not the one in use");
        final int cards = row.get("cards").getAsInt();
        Assert.assertTrue(cards >= 40, "the starting deck is too small: " + cards);
        host.got.clear();
        sessions.onMessage(host, message("conquestCommander", "op", "edit", "name", commander));
        final JsonObject editor = host.awaitMatching("editor", m -> m.has("state") && !m.get("state").isJsonNull(), "the editor never opened")
                .getAsJsonObject("state");
        try {
            Assert.assertTrue(editor.get("limited").getAsBoolean(), "the conquest deck is not edited as a pool");
            Assert.assertEquals(editor.get("format").getAsString(), "PlanarConquest");
            Assert.assertEquals(editor.getAsJsonArray("commanders").get(0).getAsJsonObject().get("name").getAsString(), commander);
            Assert.assertFalse(editor.get("commanderZone").getAsBoolean(), "the editor offers to change the commander");
            // A card of the deck that is not a basic land goes back to the conquest's cards and comes back
            String card = null;
            for (final JsonElement group : editor.getAsJsonArray("main")) {
                for (final JsonElement c : group.getAsJsonObject().getAsJsonArray("cards")) {
                    final JsonObject o = c.getAsJsonObject();
                    if (o.get("count").getAsInt() == 1 && !List.of("Plains", "Island", "Swamp", "Mountain", "Forest", "Wastes").contains(o.get("name").getAsString())) {
                        card = o.get("name").getAsString();
                    }
                }
            }
            Assert.assertNotNull(card, "the starting deck has no card to move");
            sessions.onMessage(host, message("editorEdit", "op", "remove", "name", card, "from", "Main", "count", 1));
            final Deck smaller = deckWith(commander, cards - 1);
            Assert.assertTrue(smaller.get(DeckSection.Sideboard) == null || smaller.get(DeckSection.Sideboard).isEmpty(),
                    "the conquest's unused cards were saved as the deck's sideboard");
            Assert.assertEquals(smaller.getCommanders().get(0).getName(), commander, "the saved deck lost its commander");
            sessions.onMessage(host, message("editorEdit", "op", "add", "name", card, "to", "Main", "count", 1));
            deckWith(commander, cards);
            // The only copy is in the deck again, so one more would have to come from nowhere
            host.got.clear();
            sessions.onMessage(host, message("editorEdit", "op", "add", "name", card, "to", "Main", "count", 1));
            host.awaitMatching("notice", n -> true, "a card the conquest has no more copies of was not refused");
            // The commander stays the commander
            host.got.clear();
            sessions.onMessage(host, message("editorEdit", "op", "move", "name", commander, "from", "Commander", "to", "Main", "count", 1));
            host.awaitMatching("notice", n -> true, "moving the commander out was not refused");
            Assert.assertEquals(deckWith(commander, cards).getCommanders().size(), 1);
            // The conquests wait for the editor
            host.got.clear();
            sessions.onMessage(host, message("conquestDelete", "name", name));
            host.awaitMatching("error", e -> true, "deleting the conquest under the open editor was not refused");
            Assert.assertTrue(folder(name).exists());
        } finally {
            sessions.onMessage(host, TestBrowser.action("editorClose"));
        }
    }

    // Fails if a commander whose deck cannot be played can be put in use, or a name that is not a commander is taken
    @Test(timeOut = 180_000)
    public void onlyACommanderWithAPlayableDeckIsPutInUse() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        final JsonObject page = start(host, name);
        final String first = page.getAsJsonObject("current").getAsJsonObject("commander").get("name").getAsString();
        // A second commander, as a battle's reward gives one. Its deck holds only the commander until the player builds it
        final String second;
        synchronized (WebConquest.LOCK) {
            final ConquestData model = FModel.getConquest().getModel();
            PaperCard other = null;
            for (final PaperCard c : model.getCurrentPlane().getAwardableCommanders()) {
                if (!c.getName().equals(first)) {
                    other = c;
                    break;
                }
            }
            model.unlockCard(other);
            model.saveData();
            second = other.getName();
        }
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestOpen"));
        JsonObject now = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertEquals(now.getAsJsonArray("commanders").size(), 2);
        Assert.assertFalse(commanderRow(now, second).get("problem").isJsonNull(), "an empty deck is not reported");
        host.got.clear();
        sessions.onMessage(host, message("conquestCommander", "op", "select", "name", second));
        host.awaitMatching("error", e -> true, "a commander with an unplayable deck was put in use");
        now = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertTrue(commanderRow(now, first).get("selected").getAsBoolean(), "the commander in use changed");
        host.got.clear();
        sessions.onMessage(host, message("conquestCommander", "op", "select", "name", "Black Lotus"));
        host.awaitMatching("error", e -> true, "a card that is not a commander of the conquest was taken");
    }

    // Fails if opening, renaming or deleting a conquest does not follow the saved conquests
    @Test(timeOut = 180_000)
    public void conquestsAreOpenedRenamedAndDeleted() throws Exception {
        final TestBrowser host = host();
        final String first = name();
        final String second = name();
        start(host, first);
        Assert.assertEquals(current(start(host, second)), second);
        host.got.clear();
        sessions.onMessage(host, message("conquestLoad", "name", first));
        Assert.assertEquals(current(host.awaitMatching("conquests", q -> true, "the conquests were never sent")), first);
        // Renaming the current conquest keeps it current, moves its folder and keeps its deck
        final String renamed = name();
        host.got.clear();
        sessions.onMessage(host, message("conquestRename", "name", first, "to", renamed));
        JsonObject page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertEquals(current(page), renamed);
        Assert.assertFalse(lists(page, first), "the old name is still listed");
        Assert.assertFalse(folder(first).exists(), "the old folder is still there");
        Assert.assertTrue(new File(folder(renamed), "data.xml").isFile(), "the renamed conquest has no save");
        synchronized (WebConquest.LOCK) {
            Assert.assertTrue(FModel.getConquest().getModel().getSelectedCommander().getDeck().getMain().countAll() > 0, "the renamed conquest lost its deck");
        }
        // A taken name is refused
        host.got.clear();
        sessions.onMessage(host, message("conquestRename", "name", renamed, "to", second));
        host.awaitMatching("error", e -> true, "a taken name was not refused");
        // The refusal is followed by the page, which must not be taken for the next answer
        host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        // Deleting the current conquest leaves none open
        host.got.clear();
        sessions.onMessage(host, message("conquestDelete", "name", renamed));
        page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertNull(current(page), "a deleted conquest is still open");
        Assert.assertFalse(lists(page, renamed));
        Assert.assertTrue(lists(page, second));
        Assert.assertFalse(folder(renamed).exists(), "the deleted conquest's folder is still there");
        host.got.clear();
        sessions.onMessage(host, message("conquestDelete", "name", "../" + second));
        host.awaitMatching("error", e -> true, "a name that is not a saved conquest was not refused");
        Assert.assertTrue(folder(second).exists());
    }
}
