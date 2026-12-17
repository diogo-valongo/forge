package forge.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.gamemodes.planarconquest.ConquestData;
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
