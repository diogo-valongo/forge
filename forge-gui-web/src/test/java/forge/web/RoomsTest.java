package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.deck.io.DeckSerializer;
import forge.web.accounts.AccountDecks;
import forge.web.accounts.Accounts;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Logins;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Tests players who are not the host and have rooms of their own: tables and matches at the same time, with their own data (Forja-Mágica). */
public class RoomsTest extends WebHubTest {
    private Logins logins;

    @AfterClass(alwaysRun = true)
    public void backToUsersDecks() {
        forge.model.FModel.useDecks(null);
    }

    @BeforeClass(dependsOnMethods = "startSessions")
    public void useOwnAccounts() throws Exception {
        logins = new Logins(new Accounts(Files.createTempDirectory("forge-rooms")));
        sessions.useLogins(logins);
        // The first account is the owner's, which gets the host's seat
        logins.accounts().create("Dona", "segredo-Dona", false);
        for (final String name : List.of("Ana", "Bia", "Caio", "Davi", "Eva")) {
            logins.accounts().create(name, "segredo-" + name, false);
            save(name, TestDecks.of("Deck of " + name, "Mountain", 24, "Raging Goblin", 36));
        }
    }

    private void save(final String account, final Deck deck) {
        final Path dir = AccountDecks.dir(logins.accounts(), logins.accounts().byName(account)).resolve("constructed");
        dir.toFile().mkdirs();
        DeckSerializer.writeDeck(deck, dir.resolve(deck.getName() + ".dck").toFile());
    }

    private TestBrowser login(final String id, final String account) {
        final TestBrowser browser = new TestBrowser();
        browsers.add(browser);
        final Account a = logins.accounts().byName(account);
        sessions.connected(browser, id, false, new Logins.Who(a, logins.newLogin(a)));
        return browser;
    }

    private TestBrowser atMenu(final String account) throws InterruptedException {
        final TestBrowser browser = login(account, account);
        final JsonObject hello = browser.awaitNewest("hello", h -> h.get("host").getAsBoolean(), account + " got no room");
        Assert.assertFalse(hello.get("main").getAsBoolean(), account + " got the host's seat");
        Assert.assertTrue(hello.get("keepsDecks").getAsBoolean(), account + "'s decks are not saved in the account");
        return browser;
    }

    private static String deckKey(final JsonObject decks, final String name) {
        for (final var d : decks.getAsJsonArray("decks")) {
            if (name.equals(d.getAsJsonObject().get("name").getAsString())) {
                return d.getAsJsonObject().get("key").getAsString();
            }
        }
        return null;
    }

    private void startAgainstComputer(final TestBrowser browser, final String deck) throws InterruptedException {
        send(browser, TestBrowser.action("lobby"));
        Assert.assertNotNull(browser.awaitLobbyWithSeat(), "no table opened");
        final int seats = browser.latestTable().getAsJsonArray("seats").size();
        for (int i = 0; i < seats; i++) {
            sessions.onMessage(browser, message("setSeat", "index", i, "deck", deck));
        }
        sessions.onMessage(browser, message("ready", "ready", true));
        browser.awaitLobby(l -> l.get("canStart").getAsBoolean(), "the table never became ready");
        sessions.onMessage(browser, message("start", "spectate", false));
        browser.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the match never started");
        browser.awaitMatching("state", s -> s.get("full").getAsBoolean(), "the match was never shown");
    }

    private void endMatch(final TestBrowser browser) throws InterruptedException {
        send(browser, TestBrowser.action("leave"));
        browser.awaitMatching("hello", h -> !"playing".equals(h.get("screen").getAsString()), "the match was not left");
        sessions.onMessage(browser, TestBrowser.action("leaveLobby"));
        browser.awaitMatching("hello", h -> "menu".equals(h.get("screen").getAsString()), "the table was not left");
    }

    // Fails if two friends cannot each play the computer at the same time while the host has no table, if one sees the other's decks or
    // game, or if one leaving ends the other's match
    @Test(timeOut = 180_000)
    public void twoFriendsPlayTheComputerAtTheSameTime() throws Exception {
        final TestBrowser ana = atMenu("Ana");
        final TestBrowser bia = atMenu("Bia");
        sessions.onMessage(ana, TestBrowser.action("decks"));
        sessions.onMessage(bia, TestBrowser.action("decks"));
        final String hers = deckKey(ana.awaitDecks(), "Deck of Ana");
        final String others = deckKey(bia.awaitDecks(), "Deck of Bia");
        Assert.assertNotNull(hers, "Ana does not see the deck in her account");
        Assert.assertNotNull(others, "Bia does not see the deck in her account");
        Assert.assertNull(deckKey(ana.awaitDecks(), "Deck of Bia"), "Ana sees Bia's deck");

        startAgainstComputer(ana, hers);
        startAgainstComputer(bia, others);
        Assert.assertEquals(ana.hello.get("screen").getAsString(), "playing", "Bia's match ended Ana's");
        Assert.assertNull(sessions.hostLobby(), "a friend's table was opened as the host's");

        endMatch(ana);
        bia.forget();
        sessions.disconnected(bia);
        sessions.connected(bia, "Bia", false, new Logins.Who(logins.accounts().byName("Bia"), logins.newLogin(logins.accounts().byName("Bia"))));
        Assert.assertEquals(bia.awaitNewest("hello", "Bia was not greeted").get("screen").getAsString(), "playing", "Ana leaving ended Bia's match");
        endMatch(bia);
    }

    // Fails if a friend's table is not listed for the others, is joined without being asked, cannot be joined, or does not get back the
    // guest who was at it when it opens again
    @Test(timeOut = 120_000)
    public void aFriendsTableIsListedAndJoined() throws Exception {
        final TestBrowser caio = atMenu("Caio");
        final TestBrowser davi = atMenu("Davi");
        send(davi, message("joinTable", "owner", "Caio"));
        davi.awaitMatching("error", e -> true, "joining a table that is not open gave no reason");
        davi.forget();
        send(caio, TestBrowser.action("invite"));
        Assert.assertNotNull(caio.awaitLobbyWithSeat(), "Caio's table did not open");
        final JsonObject listed = davi.awaitNewest("openTables", t -> !t.getAsJsonArray("tables").isEmpty(), "the open table was not listed")
                .getAsJsonArray("tables").get(0).getAsJsonObject();
        Assert.assertEquals(listed.get("owner").getAsString(), "Caio");
        Assert.assertEquals(listed.get("free").getAsInt(), 1);
        Assert.assertEquals(davi.hello.get("screen").getAsString(), "menu", "Davi was seated without asking");

        send(davi, message("joinTable", "owner", "Caio"));
        final JsonObject seated = davi.awaitLobbyWithSeat();
        Assert.assertNotNull(seated, "Davi never took a seat");
        Assert.assertFalse(seated.get("host").getAsBoolean(), "a guest at a friend's table is treated as its host");
        Assert.assertFalse(davi.hello.get("host").getAsBoolean(), "a guest at a friend's table may still open tables");
        caio.awaitLobby(l -> seatNames(l).contains("Davi"), "Caio was not shown Davi at the table");

        davi.forget();
        send(caio, TestBrowser.action("leaveLobby"));
        davi.awaitMatching("hello", h -> "menu".equals(h.get("screen").getAsString()) && h.get("host").getAsBoolean(),
                "Davi did not go back to the start page when the table closed");
        davi.awaitNewest("openTables", t -> t.getAsJsonArray("tables").isEmpty(), "the closed table is still listed");
        davi.forget();
        send(caio, TestBrowser.action("invite"));
        Assert.assertNotNull(davi.awaitLobbyWithSeat(), "Davi did not go back to the table when it opened again");
        send(davi, TestBrowser.action("leaveLobby"));
        davi.awaitMatching("hello", h -> "menu".equals(h.get("screen").getAsString()), "Davi could not leave the table");
        send(caio, TestBrowser.action("leaveLobby"));
        caio.awaitMatching("hello", h -> "menu".equals(h.get("screen").getAsString()), "Caio could not leave the table");
    }

    // Fails if a guest without an account cannot open a table of their own, or gets the host's seat, dev mode or addresses with it
    @Test(timeOut = 120_000)
    public void aGuestWithNoAccountGetsARoomWhenTheyAsk() throws Exception {
        final TestBrowser guest = connect("nobody");
        sessions.onMessage(guest, message("setName", "name", "Visita"));
        Assert.assertFalse(guest.awaitNewest("hello", h -> "Visita".equals(str(h, "playerName")), "the guest was not named").get("host").getAsBoolean());
        Assert.assertFalse(guest.hello.get("canClaimHost").getAsBoolean(), "a guest was offered the seat that plays with the owner's data");
        send(guest, TestBrowser.action("claimHost"));
        Assert.assertTrue(sessions.hostSeatFree(), "a guest took the seat that plays with the owner's data");
        send(guest, TestBrowser.action("ownRoom"));
        final JsonObject hello = guest.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "the guest got no room");
        Assert.assertFalse(hello.get("main").getAsBoolean(), "the guest got the host's seat");
        Assert.assertFalse(hello.get("keepsDecks").getAsBoolean(), "decks of a guest with no account would be lost with the room");
        Assert.assertTrue(sessions.hostSeatFree(), "the guest took the host's seat");
        send(guest, TestBrowser.action("addresses"));
        send(guest, TestBrowser.action("lobby"));
        Assert.assertNotNull(guest.awaitLobbyWithSeat(), "the guest could not open a table");
        Assert.assertNull(guest.last("addresses"), "a guest was told the server's addresses");
        send(guest, TestBrowser.action("leaveLobby"));
        guest.awaitMatching("hello", h -> "menu".equals(h.get("screen").getAsString()), "the guest could not leave the table");
    }

    // Fails if an account is open in two browsers at once, which would let one overwrite the other's saves
    @Test(timeOut = 120_000)
    public void anAccountHasOneRoom() throws Exception {
        final TestBrowser first = login("first", "Eva");
        first.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "Eva got no room");
        final TestBrowser second = login("second", "Eva");
        second.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "Eva's newer browser got no room");
        first.awaitNewest("hello", h -> !h.get("host").getAsBoolean(), "Eva's older browser kept the room as well");

        send(second, TestBrowser.action("lobby"));
        Assert.assertNotNull(second.awaitLobbyWithSeat(), "no table opened");
        send(first, TestBrowser.action("ownRoom"));
        first.awaitMatching("error", e -> true, "Eva's older browser was not told why it has no room");
        Assert.assertFalse(first.hello.get("host").getAsBoolean(), "a second room opened while the account was in a game");
        send(second, TestBrowser.action("leaveLobby"));
        second.awaitMatching("hello", h -> "menu".equals(h.get("screen").getAsString()), "the table was not left");
    }

    // Fails if the decks that a friend made in the browser are not moved to the account, or come back after being deleted there
    @Test(timeOut = 120_000)
    public void decksKeptInTheBrowserMoveToTheAccountOnce() throws Exception {
        final TestBrowser ana = atMenu("Ana");
        final Path saved = AccountDecks.dir(logins.accounts(), logins.accounts().byName("Ana")).resolve("constructed").resolve("From browser.dck");
        final JsonObject deck = new JsonObject();
        deck.addProperty("id", "abc-1");
        deck.addProperty("text", "[metadata]\nName=From browser\n[Main]\n24 Mountain\n36 Raging Goblin\n");
        final JsonArray list = new JsonArray();
        list.add(deck);
        final JsonObject decks = TestBrowser.action("deviceDecks");
        decks.add("decks", list);
        sessions.onMessage(ana, decks);
        awaitTrue(() -> Files.isRegularFile(saved), "the browser's deck was not saved in the account");
        Files.delete(saved);
        sessions.onMessage(ana, decks);
        // Searches wait for the deck work before them
        send(ana, message("cardSearch", "query", "Mountain"));
        ana.awaitMatching("cardSearch", c -> true, "the browser's decks were never handled");
        Assert.assertFalse(Files.exists(saved), "a deck deleted from the account came back from the browser");
    }
}
