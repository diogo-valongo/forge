package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.game.Game;
import forge.game.player.Player;
import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestEvent.ChaosWheelOutcome;
import forge.item.PaperCard;
import forge.gui.GuiBase;
import forge.localinstance.properties.ForgeConstants;
import forge.model.FModel;
import forge.player.PlayerControllerHuman;
import forge.util.FileUtil;
import forge.web.conquest.WebConquest;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Tests the Planar Conquest page driven from a browser (Forja-Mágica). A conquest is started, picked, renamed and deleted through the session's messages. */
public class WebConquestTest extends WebHubTest {
    private final List<String> made = new ArrayList<>();

    /** Conquest reads and changes run as the installed GUI's background tasks. */
    @Override
    WebGuiBase gui() {
        return (WebGuiBase) GuiBase.getInterface();
    }

    /** A test that failed inside a battle must not leave its match open for the next one: the session outlives a test. */
    @Override
    @AfterMethod(alwaysRun = true)
    public void disconnectBrowsers() {
        for (final TestBrowser browser : browsers) {
            sessions.onMessage(browser, TestBrowser.action("leave"));
        }
        // Leaving runs on the host UI thread, after whatever that thread was asked before
        onUi(() -> { });
        super.disconnectBrowsers();
    }

    @Override
    void afterDisconnecting() {
        WebConquest.wheelStopsAt(null);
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

    private static JsonObject cell(final JsonObject page, final int region, final int row, final int col) {
        for (final JsonElement e : page.getAsJsonObject("map").getAsJsonArray("cells")) {
            final JsonObject c = e.getAsJsonObject();
            if (c.get("region").getAsInt() == region && c.get("row").getAsInt() == row && c.get("col").getAsInt() == col) {
                return c;
            }
        }
        throw new AssertionError("the map has no such event");
    }

    /** Starts a conquest and the battle against its first event. */
    private Game battle(final TestBrowser host) throws InterruptedException {
        start(host, name());
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestBattle"));
        final JsonObject playing = host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the battle never opened its match");
        // The browser asks before the player walks out of a battle, and words the question by this
        Assert.assertEquals(playing.get("questMatch").getAsString(), "battle");
        awaitPriority(host);
        return sessions.hostLobby().getHostedMatch().getGame();
    }

    /** Makes the opponent concede, so the player wins the game being played. */
    private void win(final TestBrowser host, final Game game) throws InterruptedException {
        host.got.clear();
        for (final Player p : game.getPlayers()) {
            if (!(p.getController() instanceof PlayerControllerHuman)) {
                p.concede();
            }
        }
        // The game notices the opponent is gone the next time it checks, which passing priority makes it do
        sessions.onMessage(host, TestBrowser.action("ok"));
        host.awaitMatching("gameOver", g -> true, "the battle never ended");
    }

    private JsonObject pageWithResult(final TestBrowser host) throws InterruptedException {
        return host.awaitMatching("conquests", q -> q.has("result") && !q.get("result").isJsonNull(), "the battle's result never reached the Conquest page");
    }

    private static int stat(final JsonObject page, final String name) {
        return page.getAsJsonObject("current").get(name).getAsInt();
    }

    // Fails if the map does not hold every event of the plane, shows an event out of reach, or lets the planeswalker go to one
    @Test(timeOut = 180_000)
    public void theMapHidesAndRefusesEventsOutOfReach() throws Exception {
        final TestBrowser host = host();
        final JsonObject page = start(host, name());
        final JsonObject map = page.getAsJsonObject("map");
        Assert.assertEquals(map.getAsJsonArray("cells").size(), map.getAsJsonArray("regions").size() * map.get("rows").getAsInt() * map.get("cols").getAsInt());
        Assert.assertEquals(map.getAsJsonArray("cells").size(), stat(page, "events"));
        final JsonObject first = cell(page, 0, 0, 0);
        Assert.assertTrue(first.get("open").getAsBoolean(), "the first event is not open");
        Assert.assertEquals(first.get("event").getAsString(), map.getAsJsonObject("here").get("event").getAsString());
        final JsonObject beside = cell(page, 0, 0, 1);
        Assert.assertFalse(beside.get("open").getAsBoolean(), "an event beside an unconquered one is open");
        Assert.assertFalse(beside.has("event"), "an event in the fog is named");
        host.got.clear();
        sessions.onMessage(host, message("conquestMove", "region", 0, "row", 0, "col", 1));
        host.awaitMatching("error", e -> true, "the planeswalker went to an event out of reach");
        final JsonObject after = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertEquals(after.getAsJsonObject("map").getAsJsonObject("here").get("col").getAsInt(), 0);
        host.got.clear();
        sessions.onMessage(host, message("conquestMove", "region", 99, "row", 0, "col", 0));
        host.awaitMatching("error", e -> true, "an event that does not exist was taken");
    }

    // Fails if a won battle does not conquer its event, give the first win's emblems and the wheel's booster, or open the events beside it
    @Test(timeOut = 180_000)
    public void aWonBattleConquersItsEventAndPaysTheWheel() throws Exception {
        WebConquest.wheelStopsAt(ChaosWheelOutcome.BOOSTER);
        final TestBrowser host = host();
        final Game game = battle(host);
        final int cardsBefore;
        final int shardsBefore;
        synchronized (WebConquest.LOCK) {
            cardsBefore = FModel.getConquest().getModel().getUnlockedCardCount();
            shardsBefore = FModel.getConquest().getModel().getAEtherShards();
        }
        win(host, game);
        // Leaving at once: the result may still be on its way to the conquest's file
        sessions.onMessage(host, TestBrowser.action("leave"));
        JsonObject page = pageWithResult(host);
        final JsonObject result = page.getAsJsonObject("result");
        Assert.assertTrue(result.get("won").getAsBoolean());
        Assert.assertFalse(result.get("left").getAsBoolean(), "a finished battle is shown as abandoned");
        Assert.assertFalse(result.get("chaos").getAsBoolean());
        // The first win, the wheel and its booster
        Assert.assertTrue(result.getAsJsonArray("prizes").size() >= 3, "the win shows too few prizes: " + result);
        int opened = 0;
        for (final JsonElement prize : result.getAsJsonArray("prizes")) {
            opened += prize.getAsJsonObject().getAsJsonArray("cards").size();
        }
        Assert.assertTrue(opened > 0, "the booster held no cards");
        Assert.assertEquals(stat(page, "conquered"), 1);
        Assert.assertEquals(stat(page, "wins"), 1);
        Assert.assertEquals(stat(page, "losses"), 0);
        Assert.assertTrue(stat(page, "emblems") > 0, "the first win gave no emblems");
        Assert.assertTrue(stat(page, "cards") > cardsBefore || stat(page, "shards") > shardsBefore, "the booster gave neither cards nor shards");
        Assert.assertEquals(cell(page, 0, 0, 0).get("tier").getAsInt(), 0);
        Assert.assertTrue(cell(page, 0, 0, 1).get("open").getAsBoolean(), "the event beside the conquered one is still in the fog");
        // The planeswalker can now go there, and the conquest's file keeps where it is
        host.got.clear();
        sessions.onMessage(host, message("conquestMove", "region", 0, "row", 0, "col", 1));
        page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertEquals(page.getAsJsonObject("map").getAsJsonObject("here").get("col").getAsInt(), 1);
        synchronized (WebConquest.LOCK) {
            final ConquestData read = new ConquestData(FModel.getConquest().getModel().getDirectory());
            Assert.assertEquals(read.getCurrentLocation().getCol(), 1);
            Assert.assertEquals(read.getCurrentPlaneData().getConqueredCount(), 1);
        }
        // The result is shown once
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestResultSeen"));
        sessions.onMessage(host, TestBrowser.action("conquestOpen"));
        Assert.assertFalse(host.awaitMatching("conquests", q -> true, "the conquests were never sent").has("result"), "the result is shown again");
    }

    // Fails if walking out of a battle is not a loss, or is recorded as a win. Ending the game in progress names a winner, who can be the player
    @Test(timeOut = 180_000, invocationCount = 2)
    public void leavingABattleCountsAsALoss() throws Exception {
        final TestBrowser host = host();
        battle(host);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        Assert.assertTrue(page.getAsJsonObject("result").get("left").getAsBoolean());
        Assert.assertFalse(page.getAsJsonObject("result").get("won").getAsBoolean());
        Assert.assertTrue(page.getAsJsonObject("result").getAsJsonArray("prizes").isEmpty());
        Assert.assertEquals(stat(page, "losses"), 1);
        Assert.assertEquals(stat(page, "wins"), 0);
        Assert.assertEquals(stat(page, "conquered"), 0);
        // Another battle can be fought at once
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestBattle"));
        host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "a second battle never opened");
    }

    // Fails if the wheel's chaos outcome does not hold the conquest until its chaos battle is fought, or a chaos battle left is not a loss
    @Test(timeOut = 180_000)
    public void theWheelCanCallForAChaosBattle() throws Exception {
        WebConquest.wheelStopsAt(ChaosWheelOutcome.CHAOS);
        final TestBrowser host = host();
        final Game game = battle(host);
        win(host, game);
        sessions.onMessage(host, TestBrowser.action("leave"));
        JsonObject page = pageWithResult(host);
        Assert.assertTrue(page.getAsJsonObject("result").get("chaos").getAsBoolean(), "the wheel did not call for a chaos battle");
        // Until it is fought the planeswalker stays where it is
        host.got.clear();
        sessions.onMessage(host, message("conquestMove", "region", 0, "row", 0, "col", 1));
        host.awaitMatching("error", e -> true, "the planeswalker moved away from a chaos battle");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("conquestChaos"));
        host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the chaos battle never opened its match");
        awaitPriority(host);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        page = pageWithResult(host);
        final JsonObject result = page.getAsJsonObject("result");
        Assert.assertTrue(result.get("chaosBattle").getAsBoolean());
        Assert.assertTrue(result.get("left").getAsBoolean());
        Assert.assertFalse(result.get("chaos").getAsBoolean(), "a chaos battle that was left is still waiting");
        synchronized (WebConquest.LOCK) {
            Assert.assertEquals(FModel.getConquest().getModel().getChaosBattleRecord().getLosses(), 1);
            Assert.assertEquals(FModel.getConquest().getModel().getChaosBattleRecord().getWins(), 0);
        }
        // The event's own record is untouched by the chaos battle
        Assert.assertEquals(stat(page, "wins"), 1);
        Assert.assertEquals(stat(page, "losses"), 0);
    }

    private JsonObject aether(final TestBrowser host, final JsonObject ask) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, ask);
        return host.awaitMatching("conquestAether", a -> true, "the Aether never answered");
    }

    // Fails if the Aether gives a card for nothing, sells one the conquest cannot pay for, or does not unlock the card it sold
    @Test(timeOut = 180_000)
    public void theAetherSellsACardForShards() throws Exception {
        final TestBrowser host = host();
        final JsonObject page = start(host, name());
        final int shards = stat(page, "shards");
        final int cards = stat(page, "cards");
        // With no filter named, the mobile app's starting filters: the commander's colours, creatures, common, low to middle cost
        final JsonObject first = aether(host, message("conquestAether", "pull", false));
        Assert.assertEquals(first.get("type").getAsString(), "CREATURE");
        Assert.assertEquals(first.get("rarity").getAsString(), "COMMON");
        Assert.assertEquals(first.get("shards").getAsInt(), shards);
        Assert.assertEquals(first.getAsJsonArray("odds").size(), 4);
        Assert.assertTrue(first.get("pool").getAsInt() >= first.get("matching").getAsInt());
        Assert.assertTrue(first.get("matching").getAsInt() >= first.get("exact").getAsInt());
        // Every colour and every cost of common creature: some card is always left on a plane
        final JsonObject wide = aether(host, message("conquestAether", "colors", "WUBRG", "type", "CREATURE", "rarity", "COMMON", "cmc", "CMC_LOW_MID", "pull", false));
        final int cost = wide.get("cost").getAsInt();
        Assert.assertTrue(cost > 0 && cost <= shards, "a common card costs " + cost);
        Assert.assertTrue(wide.get("exact").getAsInt() > 0, "the plane has no common creature left");
        final JsonObject bought = aether(host, message("conquestAether", "colors", "WUBRG", "type", "CREATURE", "rarity", "COMMON", "cmc", "CMC_LOW_MID", "pull", true));
        Assert.assertFalse(bought.get("failed").getAsBoolean());
        final String name = bought.getAsJsonObject("pulled").get("name").getAsString();
        Assert.assertEquals(bought.get("shards").getAsInt(), shards - cost);
        Assert.assertEquals(bought.get("pool").getAsInt(), wide.get("pool").getAsInt() - 1);
        synchronized (WebConquest.LOCK) {
            final ConquestData read = new ConquestData(FModel.getConquest().getModel().getDirectory());
            Assert.assertEquals(read.getAEtherShards(), shards - cost);
            Assert.assertEquals(read.getUnlockedCardCount(), cards + 1);
            boolean has = false;
            for (final PaperCard c : read.getUnlockedCards()) {
                has |= c.getName().equals(name);
            }
            Assert.assertTrue(has, "the card the Aether sold was not unlocked");
        }
        // A mythic costs more than a new conquest has
        final JsonObject dear = aether(host, message("conquestAether", "colors", "WUBRG", "type", "CREATURE", "rarity", "MYTHIC", "cmc", "CMC_LOW_MID", "pull", true));
        if (dear.get("cost").getAsInt() > shards - cost) {
            Assert.assertTrue(dear.get("failed").getAsBoolean(), "the Aether sold a card the conquest could not pay for");
            Assert.assertEquals(dear.get("shards").getAsInt(), shards - cost);
        }
        // With no colour allowed and a filter that does not exist, the answer still names real filters
        final JsonObject odd = aether(host, message("conquestAether", "colors", "", "type", "NOPE", "rarity", "COMMON", "cmc", "CMC_HIGH", "pull", false));
        Assert.assertEquals(odd.get("colors").getAsString(), "");
        Assert.assertEquals(odd.get("type").getAsString(), "CREATURE");
    }

    /** Sends the message and waits for the collection's page. A question asked on the way, such as whether to exile the card, gets its first answer. */
    private JsonObject collection(final TestBrowser host, final JsonObject ask) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, ask);
        final Set<Integer> answered = new HashSet<>();
        for (int i = 0; i < 600; i++) {
            for (final JsonObject m : new ArrayList<>(host.got)) {
                final String type = m.get("t").getAsString();
                if ("hostChoice".equals(type) && answered.add(m.get("id").getAsInt())) {
                    final JsonObject reply = message("hostChoice", "id", m.get("id").getAsInt());
                    final JsonArray first = new JsonArray();
                    first.add(0);
                    reply.add("value", first);
                    sessions.onMessage(host, reply);
                }
                if ("conquestCollection".equals(type)) {
                    return m;
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("the collection never answered");
    }

    // Fails if exiling a card gives no shards, a card of a commander's deck can be exiled, or taking a card back costs nothing
    @Test(timeOut = 180_000)
    public void aCardIsExiledAndRetrievedForShards() throws Exception {
        final TestBrowser host = host();
        final JsonObject page = start(host, name());
        final int cards = stat(page, "cards");
        // A card that no deck uses: one bought from the Aether
        final JsonObject bought = aether(host, message("conquestAether", "colors", "WUBRG", "type", "CREATURE", "rarity", "COMMON", "cmc", "CMC_LOW_MID", "pull", true));
        final String name = bought.getAsJsonObject("pulled").get("name").getAsString();
        final int shards = bought.get("shards").getAsInt();
        JsonObject list = collection(host, message("conquestCollection", "exiled", false, "query", name.toLowerCase(), "offset", 0));
        Assert.assertEquals(list.get("collection").getAsInt(), cards + 1);
        Assert.assertEquals(list.get("exile").getAsInt(), 0);
        JsonObject row = null;
        for (final JsonElement e : list.getAsJsonArray("rows")) {
            if (name.equals(e.getAsJsonObject().get("name").getAsString())) {
                row = e.getAsJsonObject();
            }
        }
        Assert.assertNotNull(row, "the card bought is not in the collection");
        final int value = row.get("shards").getAsInt();
        Assert.assertTrue(value > 0);
        list = collection(host, message("conquestExile", "retrieve", false, "index", row.get("index").getAsInt(), "name", name, "query", name.toLowerCase()));
        Assert.assertEquals(list.get("shards").getAsInt(), shards + value, "exiling the card did not pay its value");
        Assert.assertEquals(list.get("exile").getAsInt(), 1);
        Assert.assertEquals(list.get("collection").getAsInt(), cards);
        // The same place in a list that has changed names another card or none, and is refused
        // The refusal is followed by the list, which must not be taken for the next answer
        list = collection(host, message("conquestExile", "retrieve", false, "index", 0, "name", "Black Lotus", "query", ""));
        host.awaitMatching("error", e -> true, "a card that was not listed was exiled");
        Assert.assertEquals(list.get("exile").getAsInt(), 1);
        // Taking it back costs more than exiling it gave
        list = collection(host, message("conquestCollection", "exiled", true, "query", "", "offset", 0));
        Assert.assertEquals(list.getAsJsonArray("rows").size(), 1);
        final JsonObject exiled = list.getAsJsonArray("rows").get(0).getAsJsonObject();
        Assert.assertEquals(exiled.get("name").getAsString(), name);
        final int cost = exiled.get("shards").getAsInt();
        Assert.assertTrue(cost > value, "retrieving costs " + cost + " and exiling gave " + value);
        list = collection(host, message("conquestExile", "retrieve", true, "index", 0, "name", name, "query", ""));
        Assert.assertEquals(list.get("shards").getAsInt(), shards + value - cost);
        Assert.assertEquals(list.get("exile").getAsInt(), 0);
        // A card of the commander's deck stays where it is
        String inDeck = null;
        synchronized (WebConquest.LOCK) {
            // Basic lands are free, so they are not among the conquest's cards
            for (final PaperCard c : FModel.getConquest().getModel().getSelectedCommander().getDeck().getMain().toFlatList()) {
                if (!c.getRules().getType().isBasicLand()) {
                    inDeck = c.getName();
                    break;
                }
            }
        }
        final String deckCard = inDeck;
        list = collection(host, message("conquestCollection", "exiled", false, "query", deckCard.toLowerCase(), "offset", 0));
        JsonObject used = null;
        for (final JsonElement e : list.getAsJsonArray("rows")) {
            if (deckCard.equals(e.getAsJsonObject().get("name").getAsString())) {
                used = e.getAsJsonObject();
            }
        }
        Assert.assertNotNull(used, "a card of the deck is not in the collection");
        list = collection(host, message("conquestExile", "retrieve", false, "index", used.get("index").getAsInt(), "name", deckCard, "query", deckCard.toLowerCase()));
        Assert.assertEquals(list.get("exile").getAsInt(), 0, "a card of the commander's deck was exiled");
        Assert.assertEquals(list.get("shards").getAsInt(), shards + value - cost);
    }

    private static JsonObject world(final JsonObject page, final java.util.function.Predicate<JsonObject> which) {
        for (final JsonElement e : page.getAsJsonObject("travel").getAsJsonArray("worlds")) {
            if (which.test(e.getAsJsonObject())) {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    // Fails if a plane is unlocked without the emblems it costs, or the conquest does not travel to a plane it has unlocked and back
    @Test(timeOut = 180_000)
    public void aPlaneIsUnlockedWithEmblemsAndTravelledTo() throws Exception {
        final TestBrowser host = host();
        JsonObject page = start(host, name());
        final String home = world(page, w -> w.get("current").getAsBoolean()).get("name").getAsString();
        final String other = world(page, w -> !w.get("unlocked").getAsBoolean()).get("name").getAsString();
        final int cost = page.getAsJsonObject("travel").get("cost").getAsInt();
        Assert.assertTrue(cost > 0);
        // A new conquest has no emblems
        host.got.clear();
        sessions.onMessage(host, message("conquestPlaneswalk", "plane", other));
        host.awaitMatching("error", e -> true, "a plane was unlocked for nothing");
        page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertFalse(world(page, w -> other.equals(w.get("name").getAsString())).get("unlocked").getAsBoolean());
        synchronized (WebConquest.LOCK) {
            FModel.getConquest().getModel().rewardPlaneswalkEmblems(cost + 1);
        }
        host.got.clear();
        sessions.onMessage(host, message("conquestPlaneswalk", "plane", other));
        page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertTrue(world(page, w -> other.equals(w.get("name").getAsString())).get("unlocked").getAsBoolean(), "the plane was not unlocked");
        Assert.assertEquals(stat(page, "emblems"), 1);
        Assert.assertEquals(stat(page, "planes"), 2);
        Assert.assertTrue(page.getAsJsonObject("travel").get("cost").getAsInt() > cost, "the next plane costs no more than the last");
        Assert.assertTrue(world(page, w -> home.equals(w.get("name").getAsString())).get("current").getAsBoolean(), "unlocking a plane moved the conquest");
        // Travelling there shows the plane's own map, and the file keeps it
        host.got.clear();
        sessions.onMessage(host, message("conquestPlaneswalk", "plane", other));
        page = host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        Assert.assertTrue(world(page, w -> other.equals(w.get("name").getAsString())).get("current").getAsBoolean());
        Assert.assertEquals(page.getAsJsonObject("map").get("plane").getAsString(), other.replace('_', ' '));
        Assert.assertEquals(stat(page, "emblems"), 1, "travelling to an unlocked plane cost emblems");
        synchronized (WebConquest.LOCK) {
            Assert.assertEquals(new ConquestData(FModel.getConquest().getModel().getDirectory()).getCurrentPlane().getName(), other);
        }
        // A plane that does not exist and a planeswalker the conquest does not have are refused
        host.got.clear();
        sessions.onMessage(host, message("conquestPlaneswalk", "plane", "Nowhere"));
        host.awaitMatching("error", e -> true, "a plane that does not exist was taken");
        host.awaitMatching("conquests", q -> true, "the conquests were never sent");
        host.got.clear();
        sessions.onMessage(host, message("conquestPlaneswalker", "name", "Black Lotus"));
        host.awaitMatching("error", e -> true, "a card that is not a planeswalker of the conquest was taken");
    }
}
