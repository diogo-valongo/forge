package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.game.Game;
import forge.game.GameState;
import forge.game.card.Card;
import forge.game.card.CardFactoryUtil;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.match.input.InputPassPriority;
import forge.gamemodes.net.DeltaPacket;
import forge.gamemodes.net.server.RemoteClientGuiGame;
import forge.model.FModel;
import forge.player.PlayerControllerHuman;
import forge.web.match.MatchProbe;
import org.testng.Assert;
import org.testng.annotations.Test;
import org.testng.asserts.SoftAssert;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Two people at one table. Each test reads everything the server sent a browser, as a player with the browser's developer tools can. */
public class HiddenCardsTest extends WebHubTest {
    // Each card is in one place only, so its name in a message tells which zone the message gave away
    private static final Side HOST = new Side("Shivan Dragon", "Air Elemental", "Grizzly Bears", "Exalted Angel", "Craw Wurm", "Naturalize");
    private static final Side GUEST = new Side("Mahamoti Djinn", "Serra Angel", "Hill Giant", "Battering Craghorn", "Scathe Zombies", "Disenchant");

    private TestBrowser host;
    private TestBrowser guest;
    private Game game;
    private Player hostPlayer;
    private Player guestPlayer;

    private record Side(String hand, String library, String inPlay, String morph, String exiledFaceDown, String sideboard) {
        List<String> state(final String who) {
            return List.of(who + "life=20", who + "hand=" + hand, who + "library=Forest;" + library + ";Forest;Forest;Forest",
                    who + "battlefield=" + inPlay + ";" + morph + "|FaceDown", who + "exile=" + exiledFaceDown + "|FaceDown", who + "sideboard=" + sideboard);
        }
    }

    // Fails if a browser is sent the name of a card its player may not see, in any message, or is not sent one the player may see
    @Test(timeOut = 180_000)
    public void aBrowserIsSentOnlyTheCardsItsPlayerMaySee() throws Exception {
        placeCards();
        final SoftAssert told = new SoftAssert();
        check(told, "host", host, HOST, GUEST);
        check(told, "guest", guest, GUEST, HOST);
        told.assertAll();
    }

    private static void check(final SoftAssert told, final String who, final TestBrowser browser, final Side own, final Side other) {
        final String sent = browser.got.toString();
        for (final String seen : List.of(own.hand, own.inPlay, own.morph, own.sideboard, other.inPlay)) {
            told.assertTrue(sent.contains(seen), "the " + who + " was not sent " + seen);
        }
        told.assertFalse(sent.contains(other.hand), "the " + who + " was sent the other hand");
        told.assertFalse(sent.contains(other.library), "the " + who + " was sent the other library");
        told.assertFalse(sent.contains(other.morph), "the " + who + " was sent the face of the other player's face-down creature");
        told.assertFalse(sent.contains(other.exiledFaceDown), "the " + who + " was sent the other player's card exiled face down");
        told.assertFalse(sent.contains(other.sideboard), "the " + who + " was sent the other sideboard");
        told.assertFalse(sent.contains(own.library), "the " + who + " was sent their own library");
        told.assertFalse(sent.contains(own.exiledFaceDown), "the " + who + " was sent their own card exiled face down");
    }

    // Fails if an effect that lets a player look at a card does not show it, shows it at the wrong place in the library, or the browser keeps it afterwards
    @Test(timeOut = 180_000)
    public void aCardIsSentWhileItsPlayerMayLookAtIt() throws Exception {
        placeCards();
        final Card inHand = in(guestPlayer, ZoneType.Hand, GUEST.hand);
        final Card second = in(guestPlayer, ZoneType.Library, GUEST.library);
        final Card exiled = in(guestPlayer, ZoneType.Exile, null);
        final List<Card> looked = List.of(inHand, second, exiled);
        onGameThread(() -> looked.forEach(c -> c.addMayLookTemp(hostPlayer)));
        awaitTrue(() -> names(host).containsAll(List.of(GUEST.hand, GUEST.library, GUEST.exiledFaceDown)), "the host was not shown the cards it may look at");
        Assert.assertEquals(library(host, guestPlayer).indexOf(second.getId()), 1, "the card is not at its place in the library");
        Assert.assertFalse(names(host).contains(GUEST.morph), "looking at some cards showed another");
        Assert.assertTrue(names(guest).contains(GUEST.hand), "the guest lost sight of their own hand");

        onGameThread(() -> looked.forEach(c -> c.removeMayLookTemp(hostPlayer)));
        awaitTrue(() -> !names(host).contains(GUEST.hand), "the host's browser kept a card from the other hand");
        Assert.assertFalse(names(host).contains(GUEST.library), "the host's browser kept a card from the other library");
        // The engine lets a player go on looking at a card exiled face down once they have seen it
        Assert.assertTrue(names(host).contains(GUEST.exiledFaceDown), "the host lost a card exiled face down that they may still look at");
    }

    // Fails if a morph turned face up, or a card played from the other hand, stays a blank card
    @Test(timeOut = 180_000)
    public void aCardIsSentWhenItIsTurnedUpOrPlayed() throws Exception {
        placeCards();
        final Card morph = guestPlayer.getCardsIn(ZoneType.Battlefield).stream().filter(Card::isFaceDown).findFirst().orElseThrow();
        onGameThread(() -> {
            morph.forceTurnFaceUp();
            game.getAction().moveToPlay(in(guestPlayer, ZoneType.Hand, GUEST.hand), null, null);
        });
        awaitTrue(() -> names(host).containsAll(List.of(GUEST.morph, GUEST.hand)), "the host was not shown the cards in play");
    }

    // Fails if a spell cast face down is named to the other player, on the stack, in the log or anywhere else
    @Test(timeOut = 180_000)
    public void aSpellCastFaceDownIsNotNamed() throws Exception {
        placeCards();
        onGameThread(() -> {
            final Card whipcorder = Card.fromPaperCard(FModel.getMagicDb().getCommonCards().getCard("Whipcorder"), guestPlayer);
            guestPlayer.getZone(ZoneType.Hand).add(whipcorder);
            final SpellAbility faceDown = CardFactoryUtil.abilityCastFaceDown(whipcorder.getCurrentState(), true, "Morph");
            faceDown.setActivatingPlayer(guestPlayer);
            whipcorder.setSplitStateToPlayAbility(faceDown);
            faceDown.setHostCard(game.getAction().moveToStack(whipcorder, faceDown));
            game.getStack().add(faceDown);
        });
        Assert.assertFalse(game.getStack().isEmpty(), "the spell was never cast");
        awaitTrue(() -> host.got.toString().contains("Creature 2/2"), "the host was not shown the spell");
        // Each browser is told on its own thread, so the guest's message can come after the host's
        awaitTrue(() -> guest.got.toString().contains("Whipcorder"), "the guest was not shown their own card");
        Assert.assertEquals(host.got.stream().map(JsonObject::toString).filter(m -> m.contains("Whipcorder")).toList(), List.of(), "the host was told the card");
    }

    // Fails if anything sent from the deal to the end of a game, such as the first state or the log, names a card the computer never showed
    @Test(timeOut = 300_000)
    public void aWholeGameNamesNoCardThatStayedHidden() throws Exception {
        final List<Object> cards = new ArrayList<>(List.of("Forest", 16));
        for (final String name : List.of("Grizzly Bears", "Hill Giant", "Craw Wurm", "Serra Angel", "Shivan Dragon", "Air Elemental", "Mahamoti Djinn",
                "Scathe Zombies", "Llanowar Elves", "Giant Growth", "Naturalize", "Disenchant", "Shock", "Raging Goblin", "Goblin Piker", "Durkwood Boars",
                "Exalted Angel", "Battering Craghorn", "Divination", "Duress", "Elvish Visionary", "Fugitive Wizard", "Gravedigger", "Wind Drake")) {
            cards.addAll(List.of(name, 1));
        }
        // The web seat loses by drawing from an empty library a few turns in
        TestMatch.play(TestDecks.of("Islands", "Island", 12), TestDecks.of("Singles", cards.toArray()), gui -> new TestBrowser(gui, true), (local, gui, browser) -> {
            Assert.assertTrue(browser.gameOver.await(240, TimeUnit.SECONDS), "the game did not finish");
            final Player computer = local.hostedMatch().getGame().getRegisteredPlayers().stream()
                    .filter(p -> !WebTestSupport.isWebSeat(p)).findFirst().orElseThrow();
            final Set<String> hidden = new HashSet<>();
            for (final ZoneType zone : List.of(ZoneType.Library, ZoneType.Hand)) {
                computer.getCardsIn(zone).forEach(c -> hidden.add(c.getName()));
            }
            hidden.remove("Forest");
            Assert.assertTrue(hidden.size() > 5, "too few cards stayed hidden to test: " + hidden);
            final List<String> told = new ArrayList<>();
            for (final JsonObject message : browser.got) {
                final String text = message.toString();
                hidden.stream().filter(text::contains).forEach(name -> told.add(name + " in " + message.get("t").getAsString()
                        + " " + browser.got.indexOf(message) + ": " + text.substring(Math.max(0, text.indexOf(name) - 80), text.indexOf(name) + 40)));
            }
            Assert.assertEquals(told, List.of(), "cards the computer never showed");
        });
    }

    /** Starts a match between two people and puts each side's cards in place. */
    private void placeCards() throws Exception {
        host = hostAt("invite");
        final JsonObject hosted = host.awaitLobbyWithSeat();
        guest = connect("player");
        sessions.onMessage(guest, message("setName", "name", "Player"));
        final JsonObject seated = guest.awaitLobbyWithSeat();
        sessions.onMessage(host, TestBrowser.action("decks"));
        for (final TestBrowser browser : List.of(host, guest)) {
            sessions.onMessage(browser, message("setSeat", "index", (browser == host ? hosted : seated).get("mySeat").getAsInt(),
                    "deck", TestDecks.firstLegal(browser.awaitDecks())));
            sessions.onMessage(browser, message("ready", "ready", true));
        }
        host.awaitLobby(l -> l.get("canStart").getAsBoolean(), "the host could not start");
        sessions.onMessage(host, message("start", "spectate", false));
        reachPriority();
        hostPlayer = game.getPlayers().stream().filter(p -> "Host".equals(p.getName())).findFirst().orElseThrow();
        guestPlayer = game.getPlayers().stream().filter(p -> "Player".equals(p.getName())).findFirst().orElseThrow();

        // GameState calls the first player "human" and the second "ai", whoever controls them
        final boolean hostFirst = game.getPlayers().get(0) == hostPlayer;
        final List<String> lines = new ArrayList<>(List.of("activeplayer=human", "activephase=MAIN1"));
        lines.addAll((hostFirst ? HOST : GUEST).state("human"));
        lines.addAll((hostFirst ? GUEST : HOST).state("ai"));
        final GameState state = new GameState();
        state.parse(lines);
        // Only what is sent about the placed cards counts, because the decks dealt before may hold cards of the same names
        host.forget();
        guest.forget();
        TestMatch.apply(state, game);
        sendViews();
        awaitTrue(() -> names(host).contains(HOST.hand) && names(guest).contains(GUEST.hand), "a player was not shown their own hand");
    }

    /** Answers both players' questions until one of them has priority. */
    private void reachPriority() {
        final long[] lastPress = { 0 };
        awaitTrue(() -> {
            final HostedMatch match = sessions.hostLobby().getHostedMatch();
            game = match == null ? null : match.getGame();
            if (game == null) {
                return false;
            }
            for (final PlayerControllerHuman human : match.getHumanControllers()) {
                if (human.getInputQueue().getInput() instanceof InputPassPriority) {
                    return true;
                }
            }
            for (final TestBrowser browser : List.of(host, guest)) {
                for (final JsonObject m : browser.got) {
                    if ("request".equals(m.get("t").getAsString()) && answered.add(m)) {
                        sessions.onMessage(browser, TestBrowser.reply(m.get("id").getAsInt(), m.get("default")));
                    }
                }
            }
            if (System.currentTimeMillis() - lastPress[0] > 500) {
                lastPress[0] = System.currentTimeMillis();
                sessions.onMessage(host, TestBrowser.action("ok"));
                sessions.onMessage(guest, TestBrowser.action("ok"));
            }
            return false;
        }, "nobody got priority");
    }

    private void onGameThread(final Runnable change) throws InterruptedException {
        final CountDownLatch done = new CountDownLatch(1);
        game.getAction().invoke(() -> {
            change.run();
            done.countDown();
        });
        Assert.assertTrue(done.await(30, TimeUnit.SECONDS), "the game never made the change");
        sendViews();
    }

    /** Placing cards fires no game event, so the host is told to send them. */
    private void sendViews() {
        for (final PlayerControllerHuman human : sessions.hostLobby().getHostedMatch().getHumanControllers()) {
            ((RemoteClientGuiGame) human.getGui()).updateGameView();
        }
    }

    /** The card of that name in the zone, or its first card without a name. */
    private static Card in(final Player player, final ZoneType zone, final String name) {
        return player.getCardsIn(zone).stream().filter(c -> name == null || name.equals(c.getName())).findFirst().orElseThrow();
    }

    /** Every card name the browser holds now. */
    private static Set<String> names(final TestBrowser browser) {
        final Set<String> out = new HashSet<>();
        MatchProbe.objects(browser.model).values().forEach(o -> {
            if (o.has("Name")) {
                out.add(o.get("Name").getAsString());
            }
        });
        return out;
    }

    /** The card ids of a player's library, in the order the browser holds them. */
    private static List<Integer> library(final TestBrowser browser, final Player player) {
        for (final Map.Entry<Integer, JsonObject> e : MatchProbe.objects(browser.model).entrySet()) {
            if (e.getValue().has("Library") && player.getName().equals(str(e.getValue(), "LobbyPlayerName"))) {
                final List<Integer> ids = new ArrayList<>();
                final JsonArray cards = e.getValue().getAsJsonArray("Library");
                for (final JsonElement card : cards) {
                    ids.add(DeltaPacket.getIdFromDeltaKey(card.getAsJsonObject().get("ref").getAsInt()));
                }
                return ids;
            }
        }
        return List.of();
    }
}
