package forge.web;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.gamemodes.rogue.RogueIO;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.gamemodes.rogue.RogueRun;
import forge.gui.GuiBase;
import forge.util.FileUtil;
import forge.web.rogue.WebRogue;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

/**
 * Tests the Rogue Commander page driven from a browser (Forja-Mágica). A run is started, replaced and abandoned through the
 * session's messages. The runs and the player's progress are files shared with the other clients, so each test puts back what
 * was there before the tests.
 */
public class WebRogueTest extends WebHubTest {
    private File kept;

    /** The page is built as one of the installed GUI's background tasks. */
    @Override
    WebGuiBase gui() {
        return (WebGuiBase) GuiBase.getInterface();
    }

    @BeforeClass(alwaysRun = true)
    public void keepSaves() throws IOException {
        kept = Files.createTempDirectory("rogue-kept").toFile();
        copy(saves(), kept);
    }

    @Override
    void afterDisconnecting() {
        WebRogue.resetAll();
        try {
            clear(saves());
            copy(kept, saves());
        } catch (final IOException ex) {
            throw new IllegalStateException(ex);
        }
        RogueMetaProgress.reload();
    }

    /** Read late: the folders are known only once the tests have set Forge up. */
    private static File saves() {
        return new File(RogueIO.ROGUE_SAVE_DIR);
    }

    private static void clear(final File folder) {
        final File[] files = folder.listFiles();
        if (files != null) {
            for (final File file : files) {
                if (file.isDirectory()) {
                    FileUtil.deleteDirectory(file);
                } else {
                    file.delete();
                }
            }
        }
    }

    private static void copy(final File from, final File to) throws IOException {
        final File[] files = from.listFiles();
        if (files == null) {
            return;
        }
        to.mkdirs();
        for (final File file : files) {
            if (file.isFile()) {
                Files.copy(file.toPath(), new File(to, file.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static boolean absent(final JsonObject object, final String field) {
        return !object.has(field) || object.get(field).isJsonNull();
    }

    /** The page once no step runs. A question on the way is answered with its first choice, or else its first button. */
    private JsonObject settled(final TestBrowser host) throws InterruptedException {
        for (int i = 0; i < 40; i++) {
            final JsonObject page = host.awaitMatching("rogue", p -> !p.get("busy").getAsBoolean(), "the Rogue Commander page never settled");
            if (absent(page, "question")) {
                return page;
            }
            host.got.clear();
            sessions.onMessage(host, message("rogueAnswer", "id", page.getAsJsonObject("question").get("id").getAsInt(), "button", 0));
        }
        throw new AssertionError("Rogue Commander kept asking");
    }

    /** Connects the host and opens the Rogue Commander page, with no run in progress. */
    private TestBrowser host() throws InterruptedException {
        clear(saves());
        RogueMetaProgress.reload();
        final TestBrowser host = connect("host");
        sessions.onMessage(host, TestBrowser.action("claimHost"));
        Assert.assertNotNull(host.awaitMatching("hello", h -> h.get("host").getAsBoolean()));
        sessions.onMessage(host, message("setName", "name", "Host"));
        sessions.onMessage(host, TestBrowser.action("rogueOpen"));
        host.awaitMatching("hello", h -> "rogue".equals(h.get("screen").getAsString()), "the Rogue Commander page never opened");
        Assert.assertTrue(absent(settled(host), "run"), "a run is in progress before any was started");
        return host;
    }

    private static String commander(final JsonObject page, final boolean unlocked, final int skip) {
        int left = skip;
        for (final JsonElement row : page.getAsJsonArray("roster")) {
            if (row.getAsJsonObject().get("unlocked").getAsBoolean() == unlocked && left-- == 0) {
                return row.getAsJsonObject().get("name").getAsString();
            }
        }
        throw new AssertionError("no such commander on the roster");
    }

    private JsonObject begin(final TestBrowser host, final String deck) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, message("rogueBegin", "deck", deck, "descension", 0));
        return settled(host);
    }

    private JsonObject roster(final TestBrowser host) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("rogueOpen"));
        return settled(host);
    }

    // Fails if a run does not start with the commander picked, is not shown as the run in progress, or is not saved where the
    // other clients read it
    @Test(timeOut = 180_000)
    public void aRunStartsWithAnUnlockedCommanderAndIsSaved() throws Exception {
        final TestBrowser host = host();
        final JsonObject before = roster(host);
        Assert.assertTrue(before.getAsJsonArray("roster").size() > 1, "the commanders were not listed");
        final String deck = commander(before, true, 0);
        final JsonObject page = begin(host, deck);
        final JsonObject run = page.getAsJsonObject("run");
        Assert.assertNotNull(run, "the run did not start");
        Assert.assertTrue(run.get("life").getAsInt() > 0 && run.get("nodes").getAsInt() > 0 && run.get("cards").getAsInt() > 0);
        Assert.assertEquals(page.getAsJsonObject("standing").get("started").getAsInt(), before.getAsJsonObject("standing").get("started").getAsInt() + 1);
        final List<RogueRun> saved = RogueIO.loadContinuableRuns();
        Assert.assertEquals(saved.size(), 1, "the run was not saved");
        Assert.assertEquals(saved.get(0).getSelectedRogueDeck().getName(), deck);
    }

    // Fails if a locked or unknown commander starts a run
    @Test(timeOut = 180_000)
    public void aLockedCommanderStartsNoRun() throws Exception {
        final TestBrowser host = host();
        final String locked = commander(roster(host), false, 0);
        Assert.assertTrue(absent(begin(host, locked), "run"), "a locked commander started a run");
        Assert.assertTrue(absent(begin(host, "No such commander"), "run"), "an unknown commander started a run");
        Assert.assertTrue(RogueIO.loadContinuableRuns().isEmpty());
    }

    // Fails if a new run replaces the run in progress without asking, if saying no loses the run, or if the replaced run is
    // not recorded as abandoned
    @Test(timeOut = 180_000)
    public void aNewRunAsksBeforeReplacingTheRunInProgress() throws Exception {
        final TestBrowser host = host();
        final JsonObject roster = roster(host);
        final String first = commander(roster, true, 0);
        final String second = commander(roster, true, 1);
        final int past = begin(host, first).getAsJsonArray("history").size();
        final String firstRun = RogueIO.loadContinuableRuns().get(0).getName();

        host.got.clear();
        sessions.onMessage(host, message("rogueBegin", "deck", second, "descension", 0));
        JsonObject asking = host.awaitMatching("rogue", p -> !absent(p, "question"), "replacing a run was not asked about");
        JsonObject question = asking.getAsJsonObject("question");
        Assert.assertEquals(question.getAsJsonArray("buttons").size(), 2);
        // An answer to another question, or one the question does not offer, is dropped
        sessions.onMessage(host, message("rogueAnswer", "id", question.get("id").getAsInt() + 7, "button", 0));
        sessions.onMessage(host, message("rogueAnswer", "id", question.get("id").getAsInt(), "button", 5));
        host.got.clear();
        sessions.onMessage(host, message("rogueAnswer", "id", question.get("id").getAsInt(), "button", 1));
        JsonObject page = host.awaitMatching("rogue", p -> !p.get("busy").getAsBoolean() && absent(p, "question"), "the page never came back");
        Assert.assertEquals(RogueIO.loadContinuableRuns().get(0).getName(), firstRun, "saying no replaced the run");
        Assert.assertEquals(page.getAsJsonArray("history").size(), past);

        host.got.clear();
        sessions.onMessage(host, message("rogueBegin", "deck", second, "descension", 0));
        asking = host.awaitMatching("rogue", p -> !absent(p, "question"), "replacing a run was not asked about");
        question = asking.getAsJsonObject("question");
        host.got.clear();
        sessions.onMessage(host, message("rogueAnswer", "id", question.get("id").getAsInt(), "button", 0));
        page = settled(host);
        final List<RogueRun> saved = RogueIO.loadContinuableRuns();
        Assert.assertEquals(saved.size(), 1);
        Assert.assertEquals(saved.get(0).getSelectedRogueDeck().getName(), second);
        Assert.assertEquals(page.getAsJsonArray("history").size(), past + 1, "the replaced run is not in the history");
    }

    // Fails if abandoning leaves the run in progress or its save, or does not record it
    @Test(timeOut = 180_000)
    public void anAbandonedRunGoesToTheHistory() throws Exception {
        final TestBrowser host = host();
        final int past = begin(host, commander(roster(host), true, 0)).getAsJsonArray("history").size();
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("rogueAbandon"));
        final JsonObject page = host.awaitMatching("rogue", p -> !p.get("busy").getAsBoolean() && absent(p, "run"), "the run was not abandoned");
        Assert.assertEquals(page.getAsJsonArray("history").size(), past + 1);
        Assert.assertTrue(RogueIO.loadContinuableRuns().isEmpty(), "the abandoned run is still saved");
    }
}
