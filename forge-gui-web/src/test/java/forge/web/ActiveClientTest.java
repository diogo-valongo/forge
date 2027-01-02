package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.card.CardStateName;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameState;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.zone.ZoneType;
import forge.gamemodes.net.DeltaPacket;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.web.match.MatchProbe;
import forge.web.match.WebGuiGame;
import org.testng.Assert;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public class ActiveClientTest {
    @BeforeClass
    public void setUp() {
        WebTestSupport.initModel();
    }

    // Basic lands only, so the AI does nothing. The cards a test needs are placed with a GameState, never drawn
    private static Deck plains() {
        return TestDecks.of("Plains", "Plains", 40);
    }

    private static Deck forests() {
        return TestDecks.of("Forests", "Forest", 40);
    }

    // GameState calls the first player "human" and the second "ai", whoever controls them
    private static void giveWebSeat(final Game game, final String hand, final String battlefield, final String library) throws InterruptedException {
        giveWebSeat(game, hand, battlefield, library, "", "");
    }

    private static void giveWebSeat(final Game game, final String hand, final String battlefield, final String library, final String aiBattlefield,
            final String aiHand) throws InterruptedException {
        final boolean webFirst = WebTestSupport.isWebSeat(game.getPlayers().get(0));
        final String web = webFirst ? "human" : "ai";
        final String ai = webFirst ? "ai" : "human";
        final GameState state = new GameState();
        state.parse(List.of(
                "activeplayer=" + web,
                "activephase=MAIN1",
                "removesummoningsickness=true",
                web + "life=20",
                web + "hand=" + hand,
                web + "battlefield=" + battlefield,
                web + "library=" + library,
                ai + "life=20",
                ai + "hand=" + aiHand,
                ai + "battlefield=" + aiBattlefield,
                ai + "library=Forest;Forest;Forest;Forest;Forest"));
        TestMatch.apply(state, game);
    }

    // Fails if the web seat never gets the Temple's scry or Evolving Wilds' library search, including after a reload while a request is open, or if a property has no JSON form
    @Test(timeOut = 180000)
    public void actingSeatReachesScryAndLibrarySearch() throws Exception {
        TestMatch.play(plains(), forests(), gui -> TestBrowser.held(gui, 50), (local, gui, browser) -> {
            Assert.assertTrue(browser.atOwnMain.await(120, TimeUnit.SECONDS), "the web seat never reached its main phase");

            // The Temple's enter trigger scrys. Evolving Wilds searches the library
            final Game game = local.hostedMatch().getGame();
            giveWebSeat(game, "Temple of Enlightenment", "Evolving Wilds", "Plains;Plains;Plains;Plains;Plains");
            // Placing cards fires no game event. The host's resync sends them while the engine waits for this seat
            WebTestSupport.remoteGui(local.hostedMatch()).updateGameView();
            // A released browser skips a card it does not have yet, and then passes priority
            final int temple = cardKey(game, ZoneType.Hand, true, "Temple of Enlightenment", false);
            final int wilds = cardKey(game, ZoneType.Battlefield, true, "Evolving Wilds", false);
            WebHubTest.awaitTrue(() -> MatchProbe.objects(browser.model).keySet().containsAll(List.of(temple, wilds)),
                    "the browser never got the cards");
            // Release one card at a time, so the Wilds activation cannot interleave with the Temple's trigger
            browser.release("Hand:Temple of Enlightenment");
            WebHubTest.awaitTrue(() -> asked(browser, "manipulate"), "no scry reached the browser");

            browser.release("Battlefield:Evolving Wilds");
            WebHubTest.awaitTrue(() -> shown(browser, "Library"), "no library search reached the browser");
            Assert.assertTrue(browser.reloaded, "no reload happened mid-request");
            Assert.assertEquals(MatchProbe.skippedProperties(gui), 0);
            TestBrowser.command(gui, TestBrowser.action("concede"));
        });
    }

    private static boolean asked(final TestBrowser browser, final String kind) {
        return browser.all("request").stream().anyMatch(m -> kind.equals(m.get("kind").getAsString()));
    }

    private static boolean shown(final TestBrowser browser, final String zone) {
        return browser.all("zones").stream().flatMap(m -> m.getAsJsonArray("show").asList().stream())
                .anyMatch(z -> zone.equals(z.getAsJsonObject().get("zone").getAsString()));
    }

    private static boolean atPriority(final TestBrowser browser) {
        final JsonObject prompt = browser.last("prompt");
        return prompt.has("priority") && prompt.get("priority").getAsBoolean();
    }

    private static boolean okEnabled(final TestBrowser browser) {
        return browser.last("prompt").getAsJsonObject("ok").get("enabled").getAsBoolean();
    }

    // Answers the pre-game prompts with OK, then waits at the first priority prompt and returns that turn's number
    private static int keepAndHoldPriority(final WebGuiGame gui, final TestBrowser browser) throws InterruptedException {
        for (int i = 0; i < 6000 && !(browser.turn() > 0 && okEnabled(browser) && atPriority(browser)); i++) {
            if (browser.turn() == 0 && okEnabled(browser)) {
                // A press sent before the host registers the input is dropped, so press again if no new prompt follows
                final int prompts = browser.all("prompt").size();
                TestBrowser.command(gui, TestBrowser.action("ok"));
                for (int j = 0; j < 300 && browser.all("prompt").size() == prompts; j++) {
                    Thread.sleep(10);
                }
            } else {
                Thread.sleep(10);
            }
        }
        final int held = browser.turn();
        Assert.assertTrue(held > 0, "the web seat never got priority; last prompt " + browser.last("prompt"));
        return held;
    }

    private static int cardKey(final Game game, final ZoneType zone, final boolean webSeat, final String name, final boolean faceDown) {
        for (final Player p : game.getPlayers()) {
            if (WebTestSupport.isWebSeat(p) != webSeat) {
                continue;
            }
            for (final Card c : p.getCardsIn(zone)) {
                if (c.isFaceDown() == faceDown && name.equals(c.getState(CardStateName.Original).getName())) {
                    return DeltaPacket.makeDeltaKey(DeltaPacket.TYPE_CARD_VIEW, c.getId());
                }
            }
        }
        throw new AssertionError("no " + name + " in " + zone);
    }

    private static JsonArray faces(final WebGuiGame gui, final TestBrowser browser, final int key) throws InterruptedException {
        final JsonObject request = TestBrowser.action("detail");
        request.addProperty("key", key);
        TestBrowser.command(gui, request);
        for (int i = 0; i < 500; i++) {
            for (final JsonObject m : browser.all("detail")) {
                if (m.get("key").getAsInt() == key) {
                    return m.getAsJsonArray("faces");
                }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("no detail for card " + key);
    }

    // Fails if card detail leaves out a face of a double-faced, split or own face-down card, shows another face or the name of an opponent's face-down card, or the visible list holds the opponent's hand card or leaves out the player's own hand or face-down card
    @Test(timeOut = 180000)
    public void cardDetailShowsOtherFacesOnlyToThoseWhoMaySeeThem() throws Exception {
        TestMatch.play(plains(), forests(), gui -> new TestBrowser(gui, false), (local, gui, browser) -> {
            keepAndHoldPriority(gui, browser);
            final Game game = local.hostedMatch().getGame();
            giveWebSeat(game, "Fire // Ice", "Delver of Secrets;Grizzly Bears|FaceDown", "Plains;Plains;Plains", "Grizzly Bears|FaceDown", "Llanowar Elves");
            WebTestSupport.remoteGui(local.hostedMatch()).updateGameView();
            final int delver = cardKey(game, ZoneType.Battlefield, true, "Delver of Secrets", false);
            final int split = cardKey(game, ZoneType.Hand, true, "Fire // Ice", false);
            final int ownFaceDown = cardKey(game, ZoneType.Battlefield, true, "Grizzly Bears", true);
            final int theirFaceDown = cardKey(game, ZoneType.Battlefield, false, "Grizzly Bears", true);
            final int theirHand = cardKey(game, ZoneType.Hand, false, "Llanowar Elves", false);
            WebHubTest.awaitTrue(() -> MatchProbe.objects(browser.model).keySet().containsAll(List.of(delver, split, ownFaceDown, theirFaceDown)),
                    "the browser never got the cards");
            // Each state lists the visible cards among all those sent so far, so the latest state covers these cards
            final List<Integer> visible = browser.last("state").getAsJsonArray("visible").asList().stream().map(JsonElement::getAsInt).toList();
            Assert.assertTrue(visible.containsAll(List.of(split, ownFaceDown)), "the player's own hand or face-down card is not visible: " + visible);
            Assert.assertFalse(visible.contains(theirHand), "the opponent's hand card is visible: " + visible);

            Assert.assertEquals(faces(gui, browser, delver).size(), 2, "a double-faced card shows both faces");
            Assert.assertEquals(faces(gui, browser, split).size(), 3, "a split card shows the whole card and each half");
            Assert.assertEquals(faces(gui, browser, ownFaceDown).size(), 2, "the owner sees the face of their face-down card");
            final JsonArray hidden = faces(gui, browser, theirFaceDown);
            Assert.assertEquals(hidden.size(), 1, "an opponent's face-down card offers another face");
            Assert.assertFalse(hidden.toString().contains("Grizzly"), "an opponent's face-down card revealed its name: " + hidden);
            TestBrowser.command(gui, TestBrowser.action("concede"));
        });
    }

    // Fails if auto-pass, switched on during a game, stops for the opponent's spells and attacks when the web seat has nothing to play
    @Test(timeOut = 180000)
    public void autoPassCarriesAPlayerWithNoPlaysThroughTheOpponentsTurn() throws Exception {
        final String saved = FModel.getPreferences().getPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS);
        FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS, false);
        try {
            TestMatch.play(plains(), forests(), gui -> new TestBrowser(gui, false), (local, gui, browser) -> {
                keepAndHoldPriority(gui, browser);
                final Game game = local.hostedMatch().getGame();
                // With no lands, the cards the web seat draws can never be cast
                giveWebSeat(game, "", "", "Grizzly Bears;Grizzly Bears;Grizzly Bears;Grizzly Bears;Grizzly Bears",
                        "Forest;Forest;Forest;Forest;Runeclaw Bear", "Grizzly Bears;Grizzly Bears");
                final int turn = game.getPhaseHandler().getTurn();
                // The browser presses nothing after this
                TestBrowser.command(gui, TestBrowser.action("autoPass"));
                WebHubTest.awaitTrue(() -> game.getPhaseHandler().getTurn() >= turn + 4,
                        () -> "auto-pass stopped in turn " + game.getPhaseHandler().getTurn() + " of " + turn + ", " + game.getPhaseHandler().getPhase()
                                + ", stack " + game.getStack());
                final Player web = game.getPlayers().stream().filter(WebTestSupport::isWebSeat).findFirst().orElseThrow();
                Assert.assertTrue(web.getLife() < 20, "the computer never attacked, so no attack was passed");
                Assert.assertTrue(game.getPlayers().stream().filter(p -> p != web).findFirst().orElseThrow().getCardsIn(ZoneType.Battlefield).stream()
                        .anyMatch(c -> "Grizzly Bears".equals(c.getName())), "the computer never cast a spell, so no spell was passed");
                TestBrowser.command(gui, TestBrowser.action("concede"));
            });
        } finally {
            FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS, saved);
        }
    }

    // Fails if a match starts without AUTO when the player's settings ask for it, or if AUTO comes on for a player who does not want that
    @Test(timeOut = 180000)
    public void autoPassStartsWithTheMatchOnlyWhenAsked() throws Exception {
        final String saved = FModel.getPreferences().getPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS);
        try {
            for (final boolean wanted : new boolean[] {true, false}) {
                FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS, false);
                FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_ON_START, wanted);
                TestMatch.play(plains(), forests(), gui -> new TestBrowser(gui, false), (local, gui, browser) -> {
                    // By the first question of the game the match has opened
                    WebHubTest.awaitTrue(() -> browser.last("controls") != null && browser.last("prompt") != null && okEnabled(browser),
                            () -> "the match never asked anything");
                    Assert.assertEquals(browser.last("controls").get("autoPass").getAsBoolean(), wanted, "AUTO at the start of the match");
                    TestBrowser.command(gui, TestBrowser.action("concede"));
                });
            }
        } finally {
            FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS, saved);
            FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_ON_START, false);
        }
    }

    // Fails if a player with AUTO on has to press OK to resolve a spell of their own
    @Test(timeOut = 180000)
    public void autoPassResolvesThePlayersOwnSpell() throws Exception {
        final String saved = FModel.getPreferences().getPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS);
        FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS, false);
        try {
            TestMatch.play(plains(), forests(), gui -> new TestBrowser(gui, false), (local, gui, browser) -> {
                keepAndHoldPriority(gui, browser);
                final Game game = local.hostedMatch().getGame();
                // The instant and its two lands stay playable while the Bears are on the stack, so only the own-spell rule can pass
                giveWebSeat(game, "Grizzly Bears;Giant Growth", "Forest;Forest;Forest;Forest;Runeclaw Bear", "Forest;Forest;Forest");
                WebTestSupport.remoteGui(local.hostedMatch()).updateGameView();
                TestBrowser.command(gui, TestBrowser.action("autoPass"));
                final int bears = cardKey(game, ZoneType.Hand, true, "Grizzly Bears", false);
                final Player web = game.getPlayers().stream().filter(WebTestSupport::isWebSeat).findFirst().orElseThrow();
                final BooleanSupplier cast = () -> web.getCardsIn(ZoneType.Hand).stream().noneMatch(c -> "Grizzly Bears".equals(c.getName()));
                for (int i = 0; i < 40 && !cast.getAsBoolean(); i++) {
                    TestBrowser.command(gui, TestBrowser.selectCard(bears));
                    Thread.sleep(250);
                }
                Assert.assertTrue(cast.getAsBoolean(), "the web seat never started casting; last prompt " + browser.last("prompt"));
                // One press pays the mana. The browser presses nothing after this
                TestBrowser.command(gui, TestBrowser.action("ok"));
                WebHubTest.awaitTrue(() -> web.getCardsIn(ZoneType.Battlefield).stream().anyMatch(c -> "Grizzly Bears".equals(c.getName())),
                        () -> "the spell waited for an OK; AUTO " + browser.last("controls").get("autoPass") + ", stack " + game.getStack() + " shown as " + game.getView().getStack() + ", last prompt " + browser.last("prompt"));
                TestBrowser.command(gui, TestBrowser.action("concede"));
            });
        } finally {
            FModel.getPreferences().setPref(FPref.YIELD_AUTO_PASS_NO_ACTIONS, saved);
        }
    }

    // Fails if a right-click plays a card with a single action by itself instead of listing it, or if picking from the list or closing it does the wrong thing
    @Test(timeOut = 180000)
    public void rightClickListsASingleActionInsteadOfDoingIt() throws Exception {
        TestMatch.play(plains(), forests(), gui -> new TestBrowser(gui, false), (local, gui, browser) -> {
            keepAndHoldPriority(gui, browser);
            final Game game = local.hostedMatch().getGame();
            giveWebSeat(game, "Forest;Grizzly Bears", "Forest;Forest", "Forest;Forest;Forest");
            WebTestSupport.remoteGui(local.hostedMatch()).updateGameView();
            final int forest = cardKey(game, ZoneType.Hand, true, "Forest", false);
            final Player web = game.getPlayers().stream().filter(WebTestSupport::isWebSeat).findFirst().orElseThrow();
            final BooleanSupplier inHand = () -> web.getCardsIn(ZoneType.Hand).stream().anyMatch(c -> "Forest".equals(c.getName()));

            // Two right-clicks in a row ask twice, and neither plays the land
            final JsonObject twice = rightClick(gui, browser, forest);
            TestBrowser.command(gui, menuClick(forest));
            TestBrowser.command(gui, menuClick(forest));
            TestBrowser.command(gui, TestBrowser.reply(twice.get("id").getAsInt(), new JsonArray()));
            for (int i = 0; i < 2; i++) {
                final int id = twice.get("id").getAsInt() + i + 1;
                WebHubTest.awaitTrue(() -> browser.last("request").get("id").getAsInt() >= id, "a repeated right-click did not open its list");
                TestBrowser.command(gui, TestBrowser.reply(id, new JsonArray()));
            }
            Thread.sleep(500);
            Assert.assertTrue(inHand.getAsBoolean(), "repeated right-clicks played the land");

            final JsonObject closed = rightClick(gui, browser, forest);
            Assert.assertEquals(closed.getAsJsonArray("options").size(), 1, "the list " + closed);
            Assert.assertEquals(closed.get("atX").getAsInt(), 40);
            TestBrowser.command(gui, TestBrowser.reply(closed.get("id").getAsInt(), new JsonArray()));

            final JsonObject list = rightClick(gui, browser, forest);
            Assert.assertTrue(inHand.getAsBoolean(), "closing the list played the land");
            final JsonArray first = new JsonArray();
            first.add(0);
            TestBrowser.command(gui, TestBrowser.reply(list.get("id").getAsInt(), first));
            WebHubTest.awaitTrue(() -> !inHand.getAsBoolean(), () -> "picking the action did not play the land; last prompt " + browser.last("prompt"));

            // The engine asks about the spell again while it is cast. The menu's answer stands, so the next thing is the payment and not a second menu,
            // even when a click that the engine ignored is left over
            final int bears = cardKey(game, ZoneType.Hand, true, "Grizzly Bears", false);
            final JsonObject cast = rightClick(gui, browser, bears);
            TestBrowser.command(gui, menuClick(bears));
            final int asked = browser.all("request").size();
            TestBrowser.command(gui, TestBrowser.reply(cast.get("id").getAsInt(), first));
            WebHubTest.awaitTrue(() -> browser.last("prompt").get("paying").getAsBoolean() || browser.all("request").size() > asked, "the spell was not cast");
            Assert.assertEquals(browser.all("request").size(), asked, "casting from the menu asked again: " + browser.last("request"));
            TestBrowser.command(gui, TestBrowser.action("concede"));
        });
    }

    private static JsonObject menuClick(final int key) {
        final JsonObject click = TestBrowser.selectCard(key);
        click.addProperty("menu", true);
        click.addProperty("x", 40);
        click.addProperty("y", 50);
        return click;
    }

    /** Right-clicks a card until its list of actions arrives, because a click made before the host's prompt is ready is dropped. */
    private static JsonObject rightClick(final WebGuiGame gui, final TestBrowser browser, final int key) throws InterruptedException {
        final int before = browser.all("request").size();
        for (int i = 0; i < 10 && browser.all("request").size() == before; i++) {
            TestBrowser.command(gui, menuClick(key));
            for (int j = 0; j < 200 && browser.all("request").size() == before; j++) {
                Thread.sleep(10);
            }
        }
        Assert.assertTrue(browser.all("request").size() > before, "no list of actions; last prompt " + browser.last("prompt"));
        return browser.last("request");
    }

    // Fails if the player the web seat picks for Jötun Grunt's "whose graveyard" choice does not map back across netplay to that player, so the Grunt is sacrificed
    @Test(timeOut = 180000)
    public void playerChoicePromptIsAnsweredFromTheWebSeat() throws Exception {
        // Passes priority, takes the first option of optional choices and presses OK to pay costs
        TestMatch.play(plains(), forests(), gui -> TestBrowser.held(gui, 50), (local, gui, browser) -> {
            Assert.assertTrue(browser.atOwnMain.await(120, TimeUnit.SECONDS), "the web seat never reached its main phase");
            final Game game = local.hostedMatch().getGame();
            final boolean webFirst = WebTestSupport.isWebSeat(game.getPlayers().get(0));
            final String web = webFirst ? "human" : "ai";
            final String ai = webFirst ? "ai" : "human";
            final GameState state = new GameState();
            // The computer's turn is ending, so the web seat's upkeep comes next
            state.parse(List.of(
                    "activeplayer=" + ai,
                    "activephase=END_OF_TURN",
                    web + "life=20",
                    ai + "life=20",
                    web + "battlefield=J\u00f6tun Grunt",
                    web + "graveyard=Plains;Plains;Plains",
                    web + "hand=",
                    web + "library=Plains;Plains;Plains;Plains;Plains",
                    ai + "battlefield=",
                    ai + "graveyard=",
                    ai + "hand=",
                    ai + "library=Forest;Forest;Forest;Forest;Forest"));
            TestMatch.apply(state, game);
            WebTestSupport.remoteGui(local.hostedMatch()).updateGameView();
            final Player seat = game.getPlayers().get(webFirst ? 0 : 1);
            final int turn = game.getPhaseHandler().getTurn();
            browser.release();
            // Wait for the web seat's next turn, past the upkeep that asks for the payment
            WebHubTest.awaitTrue(() -> game.getPhaseHandler().getTurn() > turn && game.getPhaseHandler().getPhase().isAfter(PhaseType.UPKEEP),
                    () -> "the next turn's upkeep never ended: turn " + game.getPhaseHandler().getTurn() + " in " + game.getPhaseHandler().getPhase());
            Assert.assertEquals(game.getPhaseHandler().getPlayerTurn(), seat, "the web seat's next turn never came: turn "
                    + game.getPhaseHandler().getTurn() + " in " + game.getPhaseHandler().getPhase());
            boolean gruntSurvived = false;
            for (final Card c : seat.getCardsIn(ZoneType.Battlefield)) {
                gruntSurvived |= c.getName().startsWith("J");
            }
            Assert.assertTrue(gruntSurvived, "the cumulative upkeep went unpaid and the Grunt was sacrificed");
            Assert.assertEquals(seat.getCardsIn(ZoneType.Graveyard).size(), 1, "two cards should have left the graveyard");
            TestBrowser.command(gui, TestBrowser.action("concede"));
        });
    }
}
