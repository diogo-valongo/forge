package forge.web;

import com.google.gson.JsonObject;
import forge.deck.Deck;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.web.accounts.AccountDecks;
import forge.web.accounts.Accounts;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Collection;
import forge.web.accounts.CollectionDecks;
import forge.web.accounts.Logins;
import forge.web.deck.DeckCatalog;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.nio.file.Files;
import java.util.Collections;

/** An account's collection and the decks built from it (Forja-Mágica). */
public class WebCollectionTest extends WebHubTest {
    private Logins logins;
    private Account ana;

    @BeforeClass(dependsOnMethods = "startSessions")
    public void useOwnAccounts() throws Exception {
        logins = new Logins(new Accounts(Files.createTempDirectory("forge-web-collection")));
        sessions.useLogins(logins);
        logins.accounts().create("Diogo", "segredo1", false);
        ana = logins.accounts().create("Ana", "segredo2", false);
        final PaperCard bolt = FModel.getMagicDb().getCommonCards().getCard("Lightning Bolt");
        Collection.of(logins.accounts(), ana).add(Collections.nCopies(3, bolt));
        Collection.of(logins.accounts(), ana).addPacks("booster:M11", 2);
    }

    @AfterClass(alwaysRun = true)
    public void backToUsersDecks() {
        FModel.useDecks(null);
    }

    private static Deck savedWith(final String name, final int cards) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            synchronized (DeckCatalog.DECKS) {
                final Deck saved = CollectionDecks.folder().get(name);
                if (saved != null && saved.getMain().countAll() == cards) {
                    return saved;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the collection deck never had " + cards + " cards");
    }

    // Fails if the collection page does not count the account's cards and packs, or if a collection deck can hold a card the
    // account does not own, more copies than it owns, or is saved outside the account's own Coleção folder
    @Test(timeOut = 120_000)
    public void collectionDecksUseOnlyOwnedCards() throws Exception {
        final TestBrowser browser = new TestBrowser();
        browsers.add(browser);
        sessions.connected(browser, "ana", false, new Logins.Who(ana, logins.newLogin(ana)));
        browser.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "the logged-in player did not get the host's seat");

        send(browser, message("collectionOpen"));
        final JsonObject page = browser.awaitMatching("collection", p -> true, "the collection was never sent");
        Assert.assertEquals(page.get("cards").getAsInt(), 3);
        Assert.assertEquals(page.get("packs").getAsJsonArray().get(0).getAsJsonObject().get("count").getAsInt(), 2);

        send(browser, message("collectionDeck", "op", "create"));
        final JsonObject editor = browser.awaitMatching("editor", m -> m.has("state") && !m.get("state").isJsonNull(),
                "the editor never opened on the new collection deck").getAsJsonObject("state");
        final String name = editor.get("name").getAsString();
        try {
            Assert.assertTrue(editor.get("limited").getAsBoolean(), "the collection deck is not edited as a pool of owned cards");
            send(browser, message("editorEdit", "op", "add", "name", "Lightning Bolt", "to", "Main", "count", 3));
            savedWith(name, 3);
            Assert.assertTrue(Files.isRegularFile(AccountDecks.dir(logins.accounts(), ana).resolve("constructed")
                    .resolve(CollectionDecks.FOLDER).resolve(name + ".dck")), "the deck was not saved in the account's collection folder");
            send(browser, message("editorEdit", "op", "add", "name", "Lightning Bolt", "to", "Main", "count", 1));
            browser.awaitMatching("notice", n -> true, "a fourth copy of a card owned three times was not refused");
            send(browser, message("editorEdit", "op", "add", "name", "Counterspell", "to", "Main", "count", 1));
            browser.awaitMatching("notice", n -> true, "a card the account does not own was not refused");
            Assert.assertEquals(savedWith(name, 3).getMain().countAll(), 3);
        } finally {
            send(browser, TestBrowser.action("editorClose"));
        }
    }

    // Fails if opening a pack does not take it from the stock, does not add its cards to the collection, or opens a pack the account
    // does not have
    @Test(timeOut = 120_000, dependsOnMethods = "collectionDecksUseOnlyOwnedCards")
    public void openingAPackAddsItsCards() throws Exception {
        final Collection mine = Collection.of(logins.accounts(), ana);
        mine.addPacks("booster:M10", 1);
        final int before = mine.cards().countAll();
        final TestBrowser browser = new TestBrowser();
        browsers.add(browser);
        sessions.connected(browser, "ana", false, new Logins.Who(ana, logins.newLogin(ana)));
        browser.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "the logged-in player did not get the host's seat");

        send(browser, message("collectionOpenPack", "kind", "booster:M10"));
        final JsonObject opened = browser.awaitMatching("packOpened", p -> true, "the pack was never opened");
        final int got = opened.getAsJsonArray("cards").size();
        Assert.assertTrue(got >= 14, "a Magic 2010 booster had only " + got + " cards");
        Assert.assertEquals(mine.cards().countAll(), before + got, "the pack's cards did not join the collection");
        Assert.assertFalse(mine.packs().containsKey("booster:M10"), "the opened pack stayed in the stock");
        Assert.assertEquals(opened.getAsJsonObject("collection").get("cards").getAsInt(), before + got);

        send(browser, message("collectionOpenPack", "kind", "booster:M10"));
        browser.awaitMatching("error", e -> true, "a pack the account no longer has was opened");
        Assert.assertEquals(mine.cards().countAll(), before + got);
    }

    // Fails if choosing a starting deck does not add its cards and its deck to the account's collection, if the page still offers a
    // choice afterwards, or if an account can choose twice
    @Test(timeOut = 120_000, dependsOnMethods = "openingAPackAddsItsCards")
    public void anAccountChoosesItsStartingDeckOnce() throws Exception {
        final Collection mine = Collection.of(logins.accounts(), ana);
        final int before = mine.cards().countAll();
        final TestBrowser browser = new TestBrowser();
        browsers.add(browser);
        sessions.connected(browser, "ana", false, new Logins.Who(ana, logins.newLogin(ana)));
        browser.awaitNewest("hello", h -> h.get("host").getAsBoolean(), "the logged-in player did not get the host's seat");
        send(browser, message("collectionOpen"));
        final JsonObject offered = browser.awaitMatching("collection", p -> p.getAsJsonArray("starters").size() == 5,
                "the page did not offer the five starting decks");
        Assert.assertNotNull(offered);

        send(browser, message("collectionStarter", "color", "R"));
        browser.awaitMatching("collection", p -> p.getAsJsonArray("starters").isEmpty(), "the page still offers a starting deck");
        Assert.assertEquals(mine.cards().countAll(), before + 69, "the red deck's 60 cards and 9 sideboard cards did not join");
        Assert.assertTrue(mine.cards().countByName("Goblin Gathering") >= 4);
        synchronized (DeckCatalog.DECKS) {
            Assert.assertNotNull(CollectionDecks.folder().get("Goblins Everywhere!"), "the red deck is not among the collection's decks");
        }
        send(browser, message("collectionStarter", "color", "G"));
        browser.awaitMatching("error", e -> true, "a second starting deck was not refused");
        Assert.assertEquals(mine.cards().countAll(), before + 69);
    }
}
