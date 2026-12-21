package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.game.Game;
import forge.game.player.Player;
import forge.gamemodes.rogue.RogueIO;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.gamemodes.rogue.RogueRun;
import forge.gui.GuiBase;
import forge.player.PlayerControllerHuman;
import forge.util.FileUtil;
import forge.web.rogue.WebRogue;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tests the Rogue Commander page driven from a browser (Forja-Mágica). A run is started, replaced and abandoned through the
 * session's messages. The runs and the player's progress are files shared with the other clients, so each test puts back what
 * was there before the tests.
 */
public class WebRogueTest extends WebHubTest {
    private File kept;
    /** The node the last battle started was fought at. */
    private int fought;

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

    /** A test that failed inside a battle must not leave its match open for the next one: the session outlives a test. */
    @Override
    @AfterMethod(alwaysRun = true)
    public void disconnectBrowsers() {
        for (final TestBrowser browser : browsers) {
            sessions.onMessage(browser, TestBrowser.action("leave"));
            // A browser that comes back to the page is sent it at once, before what the next test asks of it
            sessions.onMessage(browser, TestBrowser.action("rogueLeave"));
        }
        // Leaving runs on the host UI thread, after whatever that thread was asked before
        onUi(() -> { });
        super.disconnectBrowsers();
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
            final JsonObject page;
            try {
                page = host.awaitMatching("rogue", p -> !p.get("busy").getAsBoolean(), "the Rogue Commander page never settled");
            } catch (final AssertionError ex) {
                throw new AssertionError(ex.getMessage() + "; last page: " + host.last("rogue"), ex);
            }
            if (absent(page, "question")) {
                return page;
            }
            host.got.clear();
            sessions.onMessage(host, answer(page.getAsJsonObject("question")));
        }
        throw new AssertionError("Rogue Commander kept asking");
    }

    /** A question's first answer that is open, with as few of its cards as it takes. */
    private static JsonObject answer(final JsonObject question) {
        int button = 0;
        final JsonArray choices = question.getAsJsonArray("choices");
        while (button < choices.size() && !choices.get(button).getAsJsonObject().get("enabled").getAsBoolean()) {
            button++;
        }
        final JsonObject answer = message("rogueAnswer", "id", question.get("id").getAsInt(), "button", button);
        final JsonArray picks = new JsonArray();
        for (int i = 0; i < question.get("min").getAsInt(); i++) {
            picks.add(i);
        }
        answer.add("picks", picks);
        return answer;
    }

    private static JsonObject here(final JsonObject page) {
        for (final JsonElement node : page.getAsJsonObject("map").getAsJsonArray("nodes")) {
            if (node.getAsJsonObject().get("here").getAsBoolean()) {
                return node.getAsJsonObject();
            }
        }
        throw new AssertionError("the map does not say where the player is");
    }

    /** Starts a run and enters its first node, a battle. What the node asks on the way is answered. */
    private Game battle(final TestBrowser host) throws InterruptedException {
        final JsonObject page = begin(host, commander(roster(host), true, 0));
        Assert.assertTrue(BATTLES.contains(here(page).get("kind").getAsString()), "the run does not open with a battle");
        return fight(host, page);
    }

    private static final Set<String> BATTLES = Set.of("NORMAL", "ELITE", "BOSS");

    /** Enters the battle at the node the player is on. What the node asks on the way is answered. */
    private Game fight(final TestBrowser host, final JsonObject page) throws InterruptedException {
        fought = here(page).get("index").getAsInt();
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("rogueEnter"));
        final Set<Integer> answered = new HashSet<>();
        JsonObject playing = null;
        for (int i = 0; i < 6000 && playing == null; i++) {
            for (final JsonObject m : host.got) {
                final String type = m.get("t").getAsString();
                if ("hello".equals(type) && "playing".equals(m.get("screen").getAsString())) {
                    playing = m;
                } else if ("rogue".equals(type) && !absent(m, "question") && answered.add(m.getAsJsonObject("question").get("id").getAsInt())) {
                    sessions.onMessage(host, answer(m.getAsJsonObject("question")));
                }
            }
            Thread.sleep(10);
        }
        Assert.assertNotNull(playing, "the battle never opened its match");
        // The browser asks before the player walks out of a battle, and words the question by this
        Assert.assertEquals(playing.get("questMatch").getAsString(), "battle");
        awaitPriority(host);
        return sessions.hostLobby().getHostedMatch().getGame();
    }

    private static int standing(final JsonObject page, final String name) {
        return page.getAsJsonObject("standing").get(name).getAsInt();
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

    // Fails if a run comes without its path, the path does not say where the player is, or a node out of reach can be taken
    @Test(timeOut = 180_000)
    public void theMapShowsThePathAndRefusesNodesOutOfReach() throws Exception {
        final TestBrowser host = host();
        Assert.assertTrue(absent(roster(host), "map"), "a map is shown with no run");
        final JsonObject page = begin(host, commander(roster(host), true, 0));
        final JsonObject map = page.getAsJsonObject("map");
        final JsonArray nodes = map.getAsJsonArray("nodes");
        Assert.assertEquals(nodes.size(), page.getAsJsonObject("run").get("nodes").getAsInt());
        Assert.assertFalse(map.get("enter").getAsString().isBlank(), "the button that enters the node has no text");
        final JsonObject here = here(page);
        Assert.assertFalse(here.get("done").getAsBoolean());
        int last = -1;
        for (final JsonElement e : nodes) {
            final JsonObject node = e.getAsJsonObject();
            Assert.assertTrue(node.get("row").getAsInt() < map.get("rows").getAsInt());
            if (node.get("row").getAsInt() != here.get("row").getAsInt()) {
                Assert.assertFalse(node.get("open").getAsBoolean(), "a node of another stage is open");
                last = node.get("index").getAsInt();
            }
            if (node.get("hidden").getAsBoolean()) {
                Assert.assertTrue(absent(node, "name") && absent(node, "foe"), "a hidden plane is named");
            }
        }
        Assert.assertTrue(last >= 0, "the path has a single stage");
        for (final int node : new int[] { last, -1, 9999 }) {
            host.got.clear();
            sessions.onMessage(host, message("rogueSelect", "node", node));
            final JsonObject after = settled(host);
            Assert.assertEquals(here(after).get("index").getAsInt(), here.get("index").getAsInt(), "the player went to a node out of reach");
        }
    }

    // Fails if a battle walked out of is not lost, leaves its match open, or the run is neither carried on nor ended
    @Test(timeOut = 180_000)
    public void aBattleWalkedOutOfIsLost() throws Exception {
        final TestBrowser host = host();
        final int lost = standing(roster(host), "matchesLost");
        battle(host);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        host.awaitMatching("hello", h -> "rogue".equals(h.get("screen").getAsString()), "leaving the battle did not open the page again");
        final JsonObject page = settled(host);
        Assert.assertEquals(standing(page, "matchesLost"), lost + 1, "the battle walked out of was not lost");
        if (absent(page, "run")) {
            Assert.assertTrue(RogueIO.loadContinuableRuns().isEmpty(), "the run ended and is still saved");
        } else {
            Assert.assertFalse(here(page).get("done").getAsBoolean(), "a lost battle cleared its node");
        }
        Assert.assertNull(sessions.hostLobby() == null ? null : sessions.hostLobby().getHostedMatch(), "the match is still open");
    }

    // Fails if a won battle does not clear its node, move the player on along the path, or count as a win
    @Test(timeOut = 180_000)
    public void aWonBattleMovesThePlayerOn() throws Exception {
        final TestBrowser host = host();
        final int won = standing(roster(host), "matchesWon");
        final Game game = battle(host);
        final int from = fought;
        final JsonObject page = win(host, game);
        Assert.assertEquals(standing(page, "matchesWon"), won + 1, "the won battle does not count");
        Assert.assertFalse(absent(page, "run"), "the run ended with its first battle");
        final JsonObject now = here(page);
        Assert.assertNotEquals(now.get("index").getAsInt(), from, "the player did not move on");
        for (final JsonElement e : page.getAsJsonObject("map").getAsJsonArray("nodes")) {
            if (e.getAsJsonObject().get("index").getAsInt() == from) {
                Assert.assertTrue(e.getAsJsonObject().get("done").getAsBoolean(), "the won battle did not clear its node");
            }
        }
        // The run goes on where it stopped for whoever opens it next
        final List<RogueRun> saved = RogueIO.loadContinuableRuns();
        Assert.assertEquals(saved.size(), 1);
        Assert.assertEquals(saved.get(0).getCurrentNode().getRowIndex(), now.get("row").getAsInt());
    }

    /** The node of the player's stage that is a bazaar and can be gone to, or -1. */
    private static int bazaar(final JsonObject page) {
        for (final JsonElement e : page.getAsJsonObject("map").getAsJsonArray("nodes")) {
            final JsonObject node = e.getAsJsonObject();
            if ("BAZAAR".equals(node.get("kind").getAsString()) && (node.get("here").getAsBoolean() || node.get("open").getAsBoolean())) {
                return node.get("index").getAsInt();
            }
        }
        return -1;
    }

    /** Makes the opponent concede the battle being played, and leaves it for the map. */
    private JsonObject win(final TestBrowser host, final Game game) throws InterruptedException {
        host.got.clear();
        for (final Player p : game.getPlayers()) {
            if (!(p.getController() instanceof PlayerControllerHuman)) {
                p.concede();
            }
        }
        // The game notices the opponent is gone the next time it checks, which passing priority makes it do
        sessions.onMessage(host, TestBrowser.action("ok"));
        host.awaitMatching("gameOver", g -> true, "the battle never ended");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        return settled(host);
    }

    /**
     * Walks a run, winning its battles, until the path offers a bazaar, and goes to it. The path is drawn at random, so where
     * the first bazaar is cannot be known: the run is followed for as long as it takes, and a run that ends without one is
     * followed by another.
     */
    private JsonObject atBazaar(final TestBrowser host) throws InterruptedException {
        for (int run = 0; run < 3; run++) {
            JsonObject page = begin(host, commander(roster(host), true, 0));
            for (int node = 0; node < 40 && !absent(page, "run"); node++) {
                final int bazaar = bazaar(page);
                if (bazaar >= 0) {
                    if (here(page).get("index").getAsInt() != bazaar) {
                        host.got.clear();
                        sessions.onMessage(host, message("rogueSelect", "node", bazaar));
                        page = settled(host);
                    }
                    Assert.assertEquals(here(page).get("index").getAsInt(), bazaar, "the player could not go to the bazaar");
                    return page;
                }
                if (BATTLES.contains(here(page).get("kind").getAsString())) {
                    page = win(host, fight(host, page));
                } else {
                    host.got.clear();
                    sessions.onMessage(host, TestBrowser.action("rogueEnter"));
                    page = settled(host);
                }
            }
        }
        throw new AssertionError("three runs had no bazaar on the way");
    }

    /** Answers what is asked until the bazaar opens, and gives its question. */
    private JsonObject shop(final TestBrowser host, final int after) throws InterruptedException {
        int last = after;
        for (int i = 0; i < 40; i++) {
            final int from = last;
            final JsonObject page = host.awaitMatching("rogue", p -> !absent(p, "question") && p.getAsJsonObject("question").get("id").getAsInt() > from,
                    "the bazaar never opened");
            final JsonObject question = page.getAsJsonObject("question");
            if (!absent(question, "gold")) {
                return question;
            }
            last = question.get("id").getAsInt();
            sessions.onMessage(host, answer(question));
        }
        throw new AssertionError("the bazaar never opened");
    }

    // Fails if the bazaar does not price what it sells, sells for more gold than the player has, or does not charge for and
    // hand over what is bought
    @Test(timeOut = 300_000)
    public void theBazaarSellsOnlyWhatTheGoldPaysFor() throws Exception {
        final TestBrowser host = host();
        roster(host);
        final JsonObject there = atBazaar(host);
        final int stall = here(there).get("row").getAsInt();
        final JsonObject before = there.getAsJsonObject("run");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("rogueEnter"));
        JsonObject question = shop(host, 0);
        final int gold = question.get("gold").getAsInt();
        Assert.assertEquals(gold, before.get("gold").getAsInt());
        final JsonArray cards = question.getAsJsonArray("cards");
        Assert.assertTrue(cards.size() > 0, "the bazaar sells nothing");
        final JsonArray all = new JsonArray();
        int total = 0;
        int cheapest = 0;
        for (int i = 0; i < cards.size(); i++) {
            final JsonObject card = cards.get(i).getAsJsonObject();
            Assert.assertFalse(absent(card, "price"), "a thing sold has no price");
            total += card.get("price").getAsInt();
            all.add(i);
            if (card.get("price").getAsInt() < cards.get(cheapest).getAsJsonObject().get("price").getAsInt()) {
                cheapest = i;
            }
        }
        if (total > gold) {
            // More than the gold pays for: nothing is sold, and the bazaar asks again
            final JsonObject greedy = message("rogueAnswer", "id", question.get("id").getAsInt(), "button", 0);
            greedy.add("picks", all);
            sessions.onMessage(host, greedy);
            question = shop(host, question.get("id").getAsInt());
            Assert.assertEquals(question.get("gold").getAsInt(), gold, "gold was taken for a purchase the bazaar refused");
        }
        final JsonObject card = question.getAsJsonArray("cards").get(cheapest).getAsJsonObject();
        final int price = card.get("price").getAsInt();
        final boolean buys = price <= gold;
        final JsonObject answer = message("rogueAnswer", "id", question.get("id").getAsInt(), "button", 0);
        final JsonArray picks = new JsonArray();
        if (buys) {
            picks.add(cheapest);
        }
        answer.add("picks", picks);
        host.got.clear();
        sessions.onMessage(host, answer);
        final JsonObject after = settled(host);
        Assert.assertEquals(after.getAsJsonObject("run").get("gold").getAsInt(), buys ? gold - price : gold);
        if (buys && absent(card, "tag")) {
            Assert.assertEquals(after.getAsJsonObject("run").get("cards").getAsInt(), before.get("cards").getAsInt() + 1, "the card bought is not in the deck");
        }
        Assert.assertTrue(here(after).get("row").getAsInt() > stall, "the player is still at the bazaar");
    }

    private static JsonObject work(final JsonObject page, final String id) {
        for (final JsonElement e : page.getAsJsonObject("aether").getAsJsonArray("works")) {
            if (id.equals(e.getAsJsonObject().get("id").getAsString())) {
                return e.getAsJsonObject();
            }
        }
        throw new AssertionError("the Aether has no such Aetherwork");
    }

    private JsonObject aether(final TestBrowser host, final String op, final String work) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, message("rogueAether", "op", op, "work", work));
        return settled(host);
    }

    // Fails if an Aetherwork is built without the Echoes for it, building does not charge or switch it on, switching does not
    // follow the page, or a reset does not give the Echoes back
    @Test(timeOut = 180_000)
    public void echoesBuildAetherworksAndAResetGivesThemBack() throws Exception {
        final TestBrowser host = host();
        JsonObject page = roster(host);
        JsonObject first = null;
        for (final JsonElement e : page.getAsJsonObject("aether").getAsJsonArray("works")) {
            if (!e.getAsJsonObject().get("locked").getAsBoolean()) {
                first = e.getAsJsonObject();
                break;
            }
        }
        Assert.assertNotNull(first, "no Aetherwork is open to a new player");
        final String id = first.get("id").getAsString();
        final int cost = first.get("cost").getAsInt();
        Assert.assertEquals(first.get("rank").getAsInt(), 0);
        Assert.assertFalse(first.get("affordable").getAsBoolean(), "an Aetherwork is affordable with no Echoes");
        page = aether(host, "build", id);
        Assert.assertEquals(work(page, id).get("rank").getAsInt(), 0, "an Aetherwork was built with no Echoes");

        RogueMetaProgress.getInstance().addEchoes(cost + 5);
        page = aether(host, "build", id);
        Assert.assertEquals(work(page, id).get("rank").getAsInt(), 1, "the Aetherwork was not built");
        Assert.assertTrue(work(page, id).get("active").getAsBoolean(), "a new Aetherwork is not switched on");
        Assert.assertEquals(page.getAsJsonObject("aether").get("echoes").getAsInt(), 5);
        Assert.assertEquals(page.getAsJsonObject("aether").get("energy").getAsInt(), 1);

        page = aether(host, "toggle", id);
        Assert.assertFalse(work(page, id).get("active").getAsBoolean(), "the Aetherwork did not switch off");
        Assert.assertEquals(page.getAsJsonObject("aether").get("energy").getAsInt(), 0);
        page = aether(host, "toggle", "no such work");
        Assert.assertFalse(work(page, id).get("active").getAsBoolean());
        page = aether(host, "toggle", id);
        Assert.assertTrue(work(page, id).get("active").getAsBoolean(), "the Aetherwork did not switch back on");
        // The upgrades are closed to a new player
        Assert.assertTrue(absent(page.getAsJsonObject("aether"), "upgrade"));
        page = aether(host, "upgrade", null);
        Assert.assertEquals(page.getAsJsonObject("aether").get("level").getAsInt(), 0);

        // The refund is told in a question, which settled answers
        page = aether(host, "reset", null);
        Assert.assertEquals(work(page, id).get("rank").getAsInt(), 0, "the reset left an Aetherwork standing");
        Assert.assertEquals(page.getAsJsonObject("aether").get("echoes").getAsInt(), cost + 5, "the reset did not give the Echoes back");
        // It is the file every client reads
        RogueMetaProgress.reload();
        Assert.assertEquals(RogueMetaProgress.getInstance().getTotalEchoes(), cost + 5);
    }
}
