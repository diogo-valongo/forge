package forge.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckGroup;
import forge.deck.DeckSection;
import forge.game.Game;
import forge.game.player.Player;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.QuestDraftUtils;
import forge.gamemodes.quest.QuestEventDraft;
import forge.gamemodes.quest.QuestUtil;
import forge.gamemodes.quest.bazaar.QuestItemType;
import forge.gamemodes.quest.data.QuestPreferences.QPref;
import forge.gamemodes.quest.io.QuestDataIO;
import forge.gui.GuiBase;
import forge.item.InventoryItem;
import forge.item.PaperCard;
import forge.localinstance.properties.ForgeConstants;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.player.PlayerControllerHuman;
import forge.util.CardTranslation;
import forge.util.ItemPool;
import forge.web.quest.QuestDecks;
import org.testng.Assert;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tests the Quest page driven from a browser (Forja-Mágica). A quest is started, picked, and deleted through the session's messages. */
public class WebQuestTest extends WebHubTest {
    private final List<String> made = new ArrayList<>();

    /** Quest reads and changes run as the installed GUI's background tasks. */
    @Override
    WebGuiBase gui() {
        return (WebGuiBase) GuiBase.getInterface();
    }

    /**
     * A test that fails inside a match or a draft leaves it here. The session outlives the test, and the Quest page does not open
     * over a match, so without this every test after the failed one would fail too, and hide which one failed first.
     */
    @Override
    @AfterMethod(alwaysRun = true)
    public void disconnectBrowsers() {
        for (final TestBrowser browser : browsers) {
            sessions.onMessage(browser, TestBrowser.action("leave"));
            sessions.onMessage(browser, TestBrowser.action("questDraftCancel"));
        }
        // Leaving runs on the host UI thread, after whatever that thread was asked before
        onUi(() -> { });
        super.disconnectBrowsers();
    }

    @Override
    void afterDisconnecting() {
        // Under the quests' lock: a page the last test asked for may still be read
        synchronized (QuestDecks.LOCK) {
            FModel.getQuest().load(null);
        }
        for (final String name : made) {
            save(name).delete();
            new File(save(name).getPath() + ".bak").delete();
        }
        made.clear();
    }

    private static File save(final String name) {
        return new File(ForgeConstants.QUEST_SAVE_DIR, name + ".dat");
    }

    private String name() {
        final String name = "Quest test " + UUID.randomUUID().toString().substring(0, 8);
        made.add(name);
        return name;
    }

    /** Connects the host and opens the Quest page. */
    private TestBrowser host() throws InterruptedException {
        final TestBrowser host = connect("host");
        sessions.onMessage(host, TestBrowser.action("claimHost"));
        Assert.assertNotNull(host.awaitMatching("hello", h -> h.get("host").getAsBoolean()));
        sessions.onMessage(host, message("setName", "name", "Host"));
        sessions.onMessage(host, TestBrowser.action("questOpen"));
        host.awaitMatching("hello", h -> "quest".equals(h.get("screen").getAsString()), "the Quest page never opened");
        host.awaitMatching("quests", q -> true, "the quests were never sent");
        return host;
    }

    private static JsonObject classic(final String name) {
        return message("questNew", "name", name, "difficulty", 1, "fantasy", false, "commander", false, "pool", "complete", "duplicates", false);
    }

    /** The name of the page's current quest, or null when it has none. */
    private static String current(final JsonObject quests) {
        final JsonElement current = quests.get("current");
        return current == null || current.isJsonNull() ? null : current.getAsJsonObject().get("name").getAsString();
    }

    private static boolean lists(final JsonObject quests, final String name) {
        for (final JsonElement row : quests.getAsJsonArray("saved")) {
            if (name.equals(row.getAsJsonObject().get("name").getAsString())) {
                return true;
            }
        }
        return false;
    }

    /** Starts a quest and waits for the page that says it was made. */
    private JsonObject start(final TestBrowser host, final JsonObject ask) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, ask);
        return host.awaitMatching("quests", q -> q.get("made").getAsBoolean(), "the new quest was never reported");
    }

    // Fails if a new quest is not saved, not listed, or not made the current quest. Desktop opens the quest it has just made
    @Test(timeOut = 120_000)
    public void aNewQuestIsSavedAndBecomesCurrent() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        final JsonObject page = start(host, classic(name));
        Assert.assertEquals(current(page), name);
        Assert.assertTrue(lists(page, name), "the new quest is not among the saved quests");
        Assert.assertTrue(save(name).isFile(), "the new quest was not saved");
        final JsonObject standing = page.getAsJsonObject("current");
        Assert.assertEquals(standing.get("life").getAsInt(), 20);
        Assert.assertEquals(standing.get("difficulty").getAsInt(), 1);
        Assert.assertTrue(standing.get("cards").getAsInt() > 0, "the quest started with no cards");
    }

    // Fails if a quest that starts with a preconstructed deck asks for a deck to be picked before its first duel
    @Test(timeOut = 120_000)
    public void aQuestThatStartsWithADeckUsesItInDuels() throws Exception {
        final TestBrowser host = host();
        final String precon = QuestController.getPrecons().iterator().next().getName();
        final JsonObject page = start(host, message("questNew", "name", name(), "difficulty", 1, "fantasy", false, "commander", false,
                "pool", "precon", "precon", precon, "duplicates", false));
        final JsonObject standing = page.getAsJsonObject("current");
        Assert.assertEquals(standing.getAsJsonArray("decks").size(), 1);
        Assert.assertFalse(standing.get("deck").isJsonNull(), "the starting deck was not picked for the duels");
    }

    // Fails if a Commander fantasy quest loses its rules or mode on the way. Commander adds 20 life to Fantasy's 15
    @Test(timeOut = 120_000)
    public void aCommanderFantasyQuestKeepsItsRules() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        final JsonObject page = start(host, message("questNew", "name", name, "difficulty", 0, "fantasy", true, "commander", true,
                "pool", "complete", "duplicates", false));
        final JsonObject standing = page.getAsJsonObject("current");
        Assert.assertTrue(standing.get("fantasy").getAsBoolean());
        Assert.assertTrue(standing.get("commander").getAsBoolean());
        Assert.assertEquals(standing.get("life").getAsInt(), 35);
    }

    // Fails if a second quest overwrites one with the same name. Desktop refuses a taken name
    @Test(timeOut = 120_000)
    public void aTakenNameIsRefused() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, classic(name));
        final long saved = save(name).lastModified();
        final long size = save(name).length();
        host.got.clear();
        sessions.onMessage(host, classic(name));
        host.awaitMatching("error", e -> true, "the taken name was not reported");
        Assert.assertEquals(save(name).lastModified(), saved, "the quest was overwritten");
        Assert.assertEquals(save(name).length(), size, "the quest was overwritten");
    }

    // Fails if opening another quest does not change the current quest, or deleting the current quest leaves it open
    @Test(timeOut = 120_000)
    public void openingAndDeletingFollowTheSavedQuests() throws Exception {
        final TestBrowser host = host();
        final String first = name();
        final String second = name();
        start(host, classic(first));
        Assert.assertEquals(current(start(host, classic(second))), second);
        host.got.clear();
        sessions.onMessage(host, message("questLoad", "name", first));
        Assert.assertNotNull(host.awaitMatching("quests", q -> first.equals(current(q)), "the first quest was not opened"));
        host.got.clear();
        sessions.onMessage(host, message("questDelete", "name", first));
        final JsonObject page = host.awaitMatching("quests", q -> !lists(q, first), "the deleted quest is still listed");
        Assert.assertNull(current(page), "the deleted quest is still the current quest");
        Assert.assertTrue(lists(page, second));
        Assert.assertFalse(save(first).exists(), "the deleted quest's file is still there");
        Assert.assertTrue(save(second).isFile(), "deleting one quest removed another");
    }

    // Fails if a name from the page can reach a file outside the saved quests
    @Test(timeOut = 120_000)
    public void aNameCannotLeaveTheSaveFolder() throws Exception {
        final TestBrowser host = host();
        final File outside = new File(ForgeConstants.USER_QUEST_DIR, "outside-" + UUID.randomUUID().toString().substring(0, 8) + ".dat");
        Assert.assertTrue(outside.getParentFile().isDirectory() || outside.getParentFile().mkdirs());
        Assert.assertTrue(outside.createNewFile());
        try {
            final String climbing = "../" + outside.getName().replace(".dat", "");
            host.got.clear();
            sessions.onMessage(host, message("questDelete", "name", climbing));
            host.awaitMatching("error", e -> true, "the unknown quest was not reported");
            Assert.assertTrue(outside.isFile(), "a file outside the saved quests was deleted");
            host.got.clear();
            sessions.onMessage(host, classic(climbing));
            host.awaitMatching("quests", q -> q.get("made").getAsBoolean(), "the cleaned name was not accepted");
            final String cleaned = climbing.replace("../", "");
            made.add(cleaned);
            Assert.assertTrue(save(cleaned).isFile(), "the quest was not saved under its cleaned name");
            Assert.assertEquals(outside.length(), 0, "a file outside the saved quests was written");
        } finally {
            outside.delete();
        }
    }

    /** Starts a quest, makes a deck in it, and waits for the editor to open on that deck. */
    private JsonObject newDeck(final TestBrowser host, final String deck) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, message("questDeck", "op", "create", "name", deck));
        return editorOn(host, deck);
    }

    private static JsonObject editorOn(final TestBrowser host, final String deck) throws InterruptedException {
        return host.awaitMatching("editor", m -> m.has("state") && !m.get("state").isJsonNull()
                && deck.equals(m.getAsJsonObject("state").get("name").getAsString()), "the editor never opened on the quest deck");
    }

    /** The quest's saved deck, once it holds this many cards outside its sideboard. */
    private static Deck savedWith(final String deck, final int cards) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            synchronized (QuestDecks.LOCK) {
                final Deck saved = FModel.getQuest().getMyDecks().get(deck);
                if (saved != null && saved.getMain().countAll() == cards) {
                    return saved;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the quest deck never had " + cards + " cards");
    }

    /** A card the quest owns that is not a basic land, and so cannot be made from nothing. */
    private static PaperCard ownedCard(final int skip) {
        synchronized (QuestDecks.LOCK) {
            int seen = 0;
            for (final Map.Entry<PaperCard, Integer> e : FModel.getQuest().getAssets().getCardPool()) {
                if (!e.getKey().getRules().getType().isBasicLand() && seen++ == skip) {
                    return e.getKey();
                }
            }
        }
        throw new AssertionError("the quest owns too few cards");
    }

    // Fails if a quest deck can hold a card the quest does not own, or if the quest's unused cards are saved as its sideboard
    @Test(timeOut = 120_000)
    public void aQuestDeckUsesOnlyTheQuestsCards() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, classic(name));
        final JsonObject editor = newDeck(host, "Deck one").getAsJsonObject("state");
        try {
            Assert.assertTrue(editor.get("limited").getAsBoolean(), "the quest deck is not edited as a pool");
            Assert.assertEquals(editor.get("format").getAsString(), "Quest");
            final PaperCard owned = ownedCard(0);
            int copies = 0;
            synchronized (QuestDecks.LOCK) {
                for (final Map.Entry<PaperCard, Integer> e : FModel.getQuest().getAssets().getCardPool()) {
                    if (e.getKey().getName().equals(owned.getName())) {
                        copies += e.getValue();
                    }
                }
            }
            sessions.onMessage(host, message("editorEdit", "op", "add", "name", owned.getName(), "to", "Main", "count", copies));
            final Deck saved = savedWith("Deck one", copies);
            Assert.assertTrue(saved.get(DeckSection.Sideboard) == null || saved.get(DeckSection.Sideboard).isEmpty(),
                    "the quest's unused cards were saved as the deck's sideboard");
            // Every copy is in the deck now, so one more would have to come from nowhere
            host.got.clear();
            sessions.onMessage(host, message("editorEdit", "op", "add", "name", owned.getName(), "to", "Main", "count", 1));
            host.awaitMatching("notice", n -> true, "a card the quest has no more copies of was not refused");
            Assert.assertEquals(savedWith("Deck one", copies).getMain().countAll(), copies);
            // The save file holds the deck, so desktop finds it too
            synchronized (QuestDecks.LOCK) {
                Assert.assertTrue(QuestDataIO.loadData(save(name)).getAssets().getDeckStorage().contains("Deck one"), "the deck is not in the quest's save");
            }
        } finally {
            sessions.onMessage(host, TestBrowser.action("editorClose"));
        }
    }

    // Fails if editing a quest deck on the web loses the sideboard it was given on desktop
    @Test(timeOut = 120_000)
    public void aQuestDecksOwnSideboardIsKept() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, classic(name));
        // A card the quest owns one copy of, under any printing. With two, the other would rightly still be offered
        int first = 0;
        while (owned(ownedCard(first).getName()) != 1) {
            first++;
        }
        final PaperCard main = ownedCard(first);
        final PaperCard side = ownedCard(first + 1);
        synchronized (QuestDecks.LOCK) {
            final Deck deck = new Deck("Sided");
            deck.getMain().add(main, 1);
            deck.getOrCreate(DeckSection.Sideboard).add(side, 1);
            FModel.getQuest().getMyDecks().add(deck);
        }
        host.got.clear();
        sessions.onMessage(host, message("questDeck", "op", "open", "name", "Sided"));
        final JsonObject editor = editorOn(host, "Sided").getAsJsonObject("state");
        try {
            for (final JsonElement card : editor.getAsJsonArray("sideboard")) {
                Assert.assertNotEquals(card.getAsJsonObject().get("name").getAsString(), main.getName(), "a card in the deck is offered again");
            }
            sessions.onMessage(host, message("editorEdit", "op", "remove", "name", main.getName(), "from", "Main", "count", 1));
            final CardPool kept = savedWith("Sided", 0).get(DeckSection.Sideboard);
            Assert.assertEquals(kept.countAll(), 1, "the deck's own sideboard changed");
            Assert.assertEquals(kept.count(side), 1, "the deck's own sideboard changed");
        } finally {
            sessions.onMessage(host, TestBrowser.action("editorClose"));
        }
    }

    /** The quest's saved deck, once it holds these many cards in its main deck and in its own sideboard. */
    private static Deck savedWith(final String deck, final int main, final int side) throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            synchronized (QuestDecks.LOCK) {
                final Deck saved = FModel.getQuest().getMyDecks().get(deck);
                final CardPool own = saved == null ? null : saved.get(DeckSection.Sideboard);
                if (saved != null && saved.getMain().countAll() == main && (own == null ? 0 : own.countAll()) == side) {
                    return saved;
                }
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the quest deck never had " + main + " cards and " + side + " in its sideboard");
    }

    // Fails if a quest deck's own sideboard cannot be filled from the quest's cards and the main deck, emptied again, or undone,
    // or if it can hold a card the quest does not own
    @Test(timeOut = 120_000)
    public void aQuestDecksOwnSideboardIsEdited() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, classic(name));
        int first = 0;
        while (owned(ownedCard(first).getName()) != 1) {
            first++;
        }
        int second = first + 1;
        while (owned(ownedCard(second).getName()) != 1) {
            second++;
        }
        final String main = ownedCard(first).getName();
        final String side = ownedCard(second).getName();
        final JsonObject opened = newDeck(host, "Reserve").getAsJsonObject("state");
        try {
            Assert.assertEquals(opened.getAsJsonArray("reserve").size(), 0, "a new quest deck does not show its empty sideboard");
            sessions.onMessage(host, message("editorEdit", "op", "add", "name", main, "to", "Main", "count", 1));
            savedWith("Reserve", 1, 0);
            // From the quest's unused cards
            host.got.clear();
            sessions.onMessage(host, message("editorEdit", "op", "reserve", "name", side, "from", "Sideboard", "count", 1));
            Assert.assertEquals(savedWith("Reserve", 1, 1).get(DeckSection.Sideboard).countByName(side), 1);
            final JsonObject state = host.awaitMatching("editor", m -> m.has("state") && m.getAsJsonObject("state").getAsJsonArray("reserve").size() == 1,
                    "the editor never showed the card in the sideboard").getAsJsonObject("state");
            Assert.assertEquals(state.getAsJsonArray("reserve").get(0).getAsJsonObject().get("name").getAsString(), side);
            for (final JsonElement card : state.getAsJsonArray("sideboard")) {
                Assert.assertNotEquals(card.getAsJsonObject().get("name").getAsString(), side, "a card in the sideboard is still offered");
            }
            // The only copy is in the sideboard, so one more would have to come from nowhere
            host.got.clear();
            sessions.onMessage(host, message("editorEdit", "op", "reserve", "name", side, "from", "Sideboard", "count", 1));
            host.awaitMatching("notice", n -> true, "a card the quest has no more copies of was not refused");
            // From the main deck, and back
            sessions.onMessage(host, message("editorEdit", "op", "reserve", "name", main, "from", "Main", "count", 1));
            Assert.assertEquals(savedWith("Reserve", 0, 2).get(DeckSection.Sideboard).countByName(main), 1);
            sessions.onMessage(host, message("editorEdit", "op", "unreserve", "name", main, "to", "Main", "count", 1));
            Assert.assertEquals(savedWith("Reserve", 1, 1).getMain().countByName(main), 1);
            // Back to the quest's unused cards, which are not saved with the deck
            host.got.clear();
            sessions.onMessage(host, message("editorEdit", "op", "unreserve", "name", side, "to", "Sideboard", "count", 1));
            savedWith("Reserve", 1, 0);
            final JsonObject emptied = host.awaitMatching("editor", m -> m.has("state") && m.getAsJsonObject("state").getAsJsonArray("reserve").size() == 0,
                    "the editor never showed the sideboard empty").getAsJsonObject("state");
            boolean offered = false;
            for (final JsonElement card : emptied.getAsJsonArray("sideboard")) {
                offered |= card.getAsJsonObject().get("name").getAsString().equals(side);
            }
            Assert.assertTrue(offered, "the card did not go back to the quest's unused cards");
            // Undo puts the sideboard back as it was
            sessions.onMessage(host, TestBrowser.action("editorUndo"));
            Assert.assertEquals(savedWith("Reserve", 1, 1).get(DeckSection.Sideboard).countByName(side), 1, "undo did not restore the sideboard");
        } finally {
            sessions.onMessage(host, TestBrowser.action("editorClose"));
        }
    }

    private JsonObject catalog(final TestBrowser host, final String query, final int offset) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, message("questCatalog", "query", query, "offset", offset));
        return host.awaitMatching("questCatalog", m -> true, "the catalog was never sent");
    }

    // Fails if the shop's full catalog is not paged, does not find a card by name, or does not say how many copies the quest owns
    @Test(timeOut = 120_000)
    public void theShopListsEveryCardTheQuestMayHold() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        final JsonObject first = catalog(host, "", 0);
        final int total = first.get("total").getAsInt();
        Assert.assertTrue(total > 10_000, "a quest without a format does not list every card: " + total);
        Assert.assertEquals(first.getAsJsonArray("rows").size(), 60, "the catalog is not sent a page at a time");
        final JsonObject second = catalog(host, "", 60);
        Assert.assertEquals(second.get("offset").getAsInt(), 60);
        Assert.assertNotEquals(second.getAsJsonArray("rows").get(0).getAsJsonObject().get("image").getAsString(),
                first.getAsJsonArray("rows").get(0).getAsJsonObject().get("image").getAsString(), "the second page repeats the first");
        // A card the quest owns is found by part of its name, with the copies owned of that printing
        final PaperCard owned = ownedCard(0);
        int copies = 0;
        synchronized (QuestDecks.LOCK) {
            for (final Map.Entry<PaperCard, Integer> e : FModel.getQuest().getAssets().getCardPool()) {
                if (e.getKey().getName().equals(owned.getName()) && e.getKey().getEdition().equals(owned.getEdition())) {
                    copies += e.getValue();
                }
            }
        }
        final JsonObject found = catalog(host, " " + owned.getName().toUpperCase() + " ", 0);
        Assert.assertTrue(found.get("total").getAsInt() < total, "the search did not narrow the catalog");
        boolean seen = false;
        for (final JsonElement row : found.getAsJsonArray("rows")) {
            final JsonObject card = row.getAsJsonObject();
            Assert.assertTrue(card.get("name").getAsString().toLowerCase().contains(owned.getName().toLowerCase()), "a card that does not match was listed");
            if (card.get("name").getAsString().equals(owned.getName()) && card.get("edition").getAsString().equals(owned.getEdition())) {
                seen = true;
                Assert.assertEquals(card.get("owned").getAsInt(), copies, "the copies the quest owns are wrong");
                Assert.assertTrue(card.get("value").getAsInt() > 0, "the card has no value");
            }
        }
        Assert.assertTrue(seen, "a card the quest owns is not in the catalog");
        Assert.assertEquals(catalog(host, "no card has this name", 0).get("total").getAsInt(), 0);
    }

    // Fails if the deck the duels use does not follow the decks that exist
    @Test(timeOut = 120_000)
    public void theUsedDeckFollowsTheDecks() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, classic(name));
        newDeck(host, "First");
        sessions.onMessage(host, TestBrowser.action("editorClose"));
        newDeck(host, "Second");
        sessions.onMessage(host, TestBrowser.action("editorClose"));
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questOpen"));
        JsonObject page = host.awaitMatching("quests", q -> true, "the quests were never sent");
        Assert.assertEquals(page.getAsJsonObject("current").get("deck").getAsString(), "First", "the first deck made is not the one used");
        Assert.assertEquals(page.getAsJsonObject("current").getAsJsonArray("decks").size(), 2);
        host.got.clear();
        sessions.onMessage(host, message("questDeck", "op", "use", "name", "Second"));
        page = host.awaitMatching("quests", q -> true, "the quests were never sent");
        Assert.assertEquals(page.getAsJsonObject("current").get("deck").getAsString(), "Second");
        host.got.clear();
        sessions.onMessage(host, message("questDeck", "op", "delete", "name", "Second"));
        page = host.awaitMatching("quests", q -> true, "the quests were never sent");
        Assert.assertEquals(page.getAsJsonObject("current").getAsJsonArray("decks").size(), 1);
        Assert.assertEquals(page.getAsJsonObject("current").get("deck").getAsString(), "First", "the only deck left is not the one used");
        host.got.clear();
        sessions.onMessage(host, message("questDeck", "op", "create", "name", "first"));
        host.awaitMatching("error", e -> true, "a taken deck name was not refused");
    }

    // Fails if renaming a deck loses its cards, leaves the old name behind, stops the duels from using it, or takes a name in use
    @Test(timeOut = 120_000)
    public void aQuestDeckIsRenamed() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        synchronized (QuestDecks.LOCK) {
            final Deck deck = new Deck("Lands");
            deck.getMain().add(FModel.getMagicDb().getCommonCards().getCard("Forest"), 40);
            FModel.getQuest().getMyDecks().add(deck);
            FModel.getQuest().getMyDecks().add(new Deck("Other"));
            FModel.getQuest().setCurrentDeck("Lands");
        }
        final JsonObject renamed = changed(host, message("questDeckRename", "name", "Lands", "to", " Forests "));
        Assert.assertEquals(renamed.getAsJsonObject("current").get("deck").getAsString(), "Forests", "the duels do not use the renamed deck");
        Assert.assertEquals(renamed.getAsJsonObject("current").getAsJsonArray("decks").size(), 2);
        synchronized (QuestDecks.LOCK) {
            Assert.assertFalse(FModel.getQuest().getMyDecks().contains("Lands"), "the old name is still a deck");
            Assert.assertEquals(FModel.getQuest().getMyDecks().get("Forests").getMain().countAll(), 40);
            Assert.assertEquals(FModel.getQuest().getMyDecks().get("Forests").getName(), "Forests");
        }
        refused(host, message("questDeckRename", "name", "Forests", "to", "other"), "a name in use was given to a second deck");
        refused(host, message("questDeckRename", "name", "Lands", "to", "Again"), "a deck that is gone was renamed");
        refused(host, message("questDeckRename", "name", "Forests", "to", "  "), "a deck was left without a name");
        // Only the letters' case changes: the name is the deck's own, not one taken by another
        changed(host, message("questDeckRename", "name", "Forests", "to", "FORESTS"));
        Assert.assertEquals(count(q -> q.getMyDecks().size()), 2);
        synchronized (QuestDecks.LOCK) {
            Assert.assertEquals(FModel.getQuest().getMyDecks().get("FORESTS").getName(), "FORESTS");
        }
        // A deck open in the editor is saved under the name it was opened with
        host.got.clear();
        sessions.onMessage(host, message("questDeck", "op", "open", "name", "Other"));
        editorOn(host, "Other");
        host.got.clear();
        sessions.onMessage(host, message("questDeckRename", "name", "Other", "to", "Mine"));
        host.awaitMatching("error", e -> true, "a deck was renamed while the editor was open");
        Assert.assertTrue(count(q -> q.getMyDecks().contains("Other") ? 1 : 0) == 1);
    }

    /** Starts a quest with a deck of forty basic lands chosen for its duels, and opens the first duel on offer. gamesPerMatch is 1 or 3. */
    private Game duel(final TestBrowser host, final String gamesPerMatch) throws InterruptedException {
        start(host, classic(name()));
        synchronized (QuestDecks.LOCK) {
            final Deck deck = new Deck("Lands");
            deck.getMain().add(FModel.getMagicDb().getCommonCards().getCard("Forest"), 40);
            FModel.getQuest().getMyDecks().add(deck);
            FModel.getQuest().setCurrentDeck("Lands");
            FModel.getQuest().setMatchLength(gamesPerMatch);
        }
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questOpen"));
        final JsonObject page = host.awaitMatching("quests", q -> true, "the quests were never sent");
        Assert.assertFalse(page.getAsJsonObject("current").getAsJsonArray("duels").isEmpty(), "the quest offers no duels");
        host.got.clear();
        sessions.onMessage(host, message("questDuel", "index", 0));
        final JsonObject playing = host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the duel never opened its match");
        // The browser asks before the player walks out of a duel, and words the question by this
        Assert.assertEquals(playing.get("questMatch").getAsString(), "duel");
        awaitPriority(host);
        return sessions.hostLobby().getHostedMatch().getGame();
    }

    /** The Quest page sent once the duel's result is on it. Questions asked on the way, such as which booster to take, get their first answer. */
    private JsonObject pageWithResult(final TestBrowser host) throws InterruptedException {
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
                if ("quests".equals(type) && m.has("result") && !m.get("result").isJsonNull()) {
                    return m;
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("the duel's result never reached the Quest page");
    }

    private static int count(final java.util.function.ToIntFunction<QuestController> what) {
        synchronized (QuestDecks.LOCK) {
            return what.applyAsInt(FModel.getQuest());
        }
    }

    // Fails if a lost duel is not recorded as a loss, or is recorded before the match is over
    @Test(timeOut = 120_000)
    public void aLostDuelIsRecorded() throws Exception {
        final TestBrowser host = host();
        duel(host, "1");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("concede"));
        host.awaitMatching("gameOver", g -> true, "the duel never ended");
        awaitTrue(() -> count(q -> q.getAchievements().getLost()) == 1, () -> "the loss was never recorded");
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        final JsonObject result = page.getAsJsonObject("result");
        Assert.assertFalse(result.get("won").getAsBoolean());
        Assert.assertFalse(result.get("left").getAsBoolean(), "a finished duel is shown as abandoned");
        Assert.assertEquals(page.getAsJsonObject("current").get("losses").getAsInt(), 1);
        Assert.assertEquals(count(q -> q.getAchievements().getLost()), 1, "leaving after the match recorded the loss twice");
    }

    // Fails if walking out of a duel costs nothing. Desktop's only way out of an unfinished match is to pay the loss
    @Test(timeOut = 120_000)
    public void leavingADuelCountsAsALoss() throws Exception {
        final TestBrowser host = host();
        duel(host, "3");
        final long before = count(q -> (int) q.getAssets().getCredits());
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        Assert.assertTrue(page.getAsJsonObject("result").get("left").getAsBoolean());
        Assert.assertEquals(page.getAsJsonObject("current").get("losses").getAsInt(), 1);
        Assert.assertTrue(page.getAsJsonObject("current").get("credits").getAsLong() < before, "leaving the duel cost no credits");
        Assert.assertEquals(count(q -> q.getAchievements().getWin()), 0);
    }

    // Fails if walking out of a one-game duel is recorded as a win. Ending the game in progress names a winner, who can be the player
    @Test(timeOut = 120_000, invocationCount = 3)
    public void leavingAOneGameDuelCountsAsALoss() throws Exception {
        final TestBrowser host = host();
        duel(host, "1");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        Assert.assertTrue(page.getAsJsonObject("result").get("left").getAsBoolean());
        Assert.assertFalse(page.getAsJsonObject("result").get("won").getAsBoolean());
        Assert.assertEquals(count(q -> q.getAchievements().getLost()), 1);
        Assert.assertEquals(count(q -> q.getAchievements().getWin()), 0, "walking out of the duel was recorded as a win");
    }

    private static boolean absent(final JsonObject object, final String field) {
        return object.get(field) == null || object.get(field).isJsonNull();
    }

    // Fails if a won duel pays nothing or is not recorded as a win
    @Test(timeOut = 120_000)
    public void aWonDuelPaysCredits() throws Exception {
        final TestBrowser host = host();
        final Game game = duel(host, "1");
        final long before = count(q -> (int) q.getAssets().getCredits());
        host.got.clear();
        for (final Player p : game.getPlayers()) {
            if (!(p.getController() instanceof PlayerControllerHuman)) {
                p.concede();
            }
        }
        // The game notices the opponent is gone the next time it checks, which passing priority makes it do
        sessions.onMessage(host, TestBrowser.action("ok"));
        host.awaitMatching("gameOver", g -> true, "the duel never ended");
        // Leaving at once: the rewards are still being worked out, and may be asking which booster to take
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        final JsonObject result = page.getAsJsonObject("result");
        Assert.assertTrue(result.get("won").getAsBoolean());
        Assert.assertFalse(result.getAsJsonArray("rewards").isEmpty(), "the win shows no rewards");
        Assert.assertTrue(page.getAsJsonObject("current").get("credits").getAsLong() > before, "the win paid no credits");
        Assert.assertEquals(page.getAsJsonObject("current").get("wins").getAsInt(), 1);
    }

    /** Asks for the current quest's shop and waits for it. */
    private JsonObject shop(final TestBrowser host) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questShop"));
        return host.awaitMatching("questShop", m -> true, "the shop was never sent");
    }

    /** Buys or sells copies of a row of the shop and waits for the shop that answers. */
    private JsonObject trade(final TestBrowser host, final boolean sell, final int index, final String name, final int count) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, message("questTrade", "sell", sell, "index", index, "name", name, "count", count));
        return host.awaitMatching("questShop", m -> true, "the trade was never answered");
    }

    /** The place of the first row of this kind that costs no more than this, or -1. */
    private static int rowOf(final JsonArray rows, final String kind, final long atMost) {
        for (int i = 0; i < rows.size(); i++) {
            final JsonObject row = rows.get(i).getAsJsonObject();
            if (kind.equals(row.get("kind").getAsString()) && row.get("price").getAsLong() <= atMost) {
                return i;
            }
        }
        return -1;
    }

    private static int owned(final String card) {
        synchronized (QuestDecks.LOCK) {
            int copies = 0;
            for (final Map.Entry<PaperCard, Integer> e : FModel.getQuest().getAssets().getCardPool()) {
                if (e.getKey().getName().equals(card)) {
                    copies += e.getValue();
                }
            }
            return copies;
        }
    }

    private static void credits(final long credits) {
        synchronized (QuestDecks.LOCK) {
            FModel.getQuest().getAssets().setCredits(credits);
        }
    }

    // Fails if a bought card is not paid for, not added to the quest, not taken from the stock, or not saved
    @Test(timeOut = 120_000)
    public void aBoughtCardIsPaidForAndJoinsTheQuest() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, classic(name));
        credits(1000);
        final JsonObject before = shop(host);
        final JsonArray stock = before.getAsJsonArray("stock");
        final int index = rowOf(stock, "card", 1000);
        Assert.assertTrue(index >= 0, "the shop sells no card");
        final JsonObject row = stock.get(index).getAsJsonObject();
        final String card = row.get("name").getAsString();
        final int had = owned(card);
        final JsonObject after = trade(host, false, index, card, 1);
        Assert.assertEquals(after.get("credits").getAsLong(), 1000 - row.get("price").getAsLong());
        Assert.assertEquals(after.get("bought").getAsString(), card);
        Assert.assertTrue(after.get("found") == null || after.get("found").isJsonNull(), "a single card is shown as an opened pack");
        Assert.assertEquals(owned(card), had + 1);
        int left = 0;
        for (final JsonElement e : after.getAsJsonArray("stock")) {
            left += e.getAsJsonObject().get("count").getAsInt();
        }
        int was = 0;
        for (final JsonElement e : stock) {
            was += e.getAsJsonObject().get("count").getAsInt();
        }
        Assert.assertEquals(left, was - 1, "the bought card is still for sale");
        synchronized (QuestDecks.LOCK) {
            Assert.assertEquals(QuestDataIO.loadData(save(name)).getAssets().getCredits(), after.get("credits").getAsLong(), "the purchase was not saved");
        }
    }

    // Fails if the shop sells on credit, or trades a row that is no longer where the page says
    @Test(timeOut = 120_000)
    public void aPurchaseTheQuestCannotPayOrThatIsOutOfDateIsRefused() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        credits(1000);
        final JsonArray stock = shop(host).getAsJsonArray("stock");
        final int index = rowOf(stock, "card", 1000);
        final String card = stock.get(index).getAsJsonObject().get("name").getAsString();
        final int had = owned(card);
        host.got.clear();
        sessions.onMessage(host, message("questTrade", "sell", false, "index", index, "name", card + " (another)", "count", 1));
        host.awaitMatching("error", e -> true, "a row that is not the one named was traded");
        host.got.clear();
        sessions.onMessage(host, message("questTrade", "sell", false, "index", index, "name", card, "count", 1000));
        host.awaitMatching("error", e -> true, "more copies than the shop has were sold");
        // The page's list is older than the shop: the quest was restocked, as after a duel, and no longer sells that card
        synchronized (QuestDecks.LOCK) {
            final ItemPool<InventoryItem> gone = new ItemPool<>(InventoryItem.class);
            for (final Map.Entry<InventoryItem, Integer> e : FModel.getQuest().getCards().getShopList()) {
                if (e.getKey() instanceof PaperCard c && c.getName().equals(card)) {
                    gone.add(e.getKey(), e.getValue());
                }
            }
            FModel.getQuest().getCards().removeFromShop(gone);
        }
        host.got.clear();
        sessions.onMessage(host, message("questTrade", "sell", false, "index", index, "name", card, "count", 1));
        host.awaitMatching("error", e -> true, "a card the shop no longer has was sold");
        Assert.assertEquals(owned(card), had);
        final JsonArray restocked = shop(host).getAsJsonArray("stock");
        final int other = rowOf(restocked, "card", 1000);
        final String otherCard = restocked.get(other).getAsJsonObject().get("name").getAsString();
        final int hadOther = owned(otherCard);
        credits(0);
        host.got.clear();
        sessions.onMessage(host, message("questTrade", "sell", false, "index", other, "name", otherCard, "count", 1));
        host.awaitMatching("error", e -> true, "the shop sold on credit");
        Assert.assertEquals(owned(otherCard), hadOther);
        host.awaitMatching("questShop", m -> m.get("credits").getAsLong() == 0, "the refused purchase was not answered with the shop");
        Assert.assertEquals(owned(card), had);
        Assert.assertEquals(count(q -> (int) q.getAssets().getCredits()), 0);
    }

    // Fails if an opened pack does not say which cards it held, or holds none
    @Test(timeOut = 120_000)
    public void aBoughtBoosterShowsItsCards() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        credits(100_000);
        final JsonArray stock = shop(host).getAsJsonArray("stock");
        final int index = rowOf(stock, "booster", 100_000);
        Assert.assertTrue(index >= 0, "the shop sells no booster");
        final int cards = count(q -> q.getAssets().getCardPool().countAll());
        final JsonObject after = trade(host, false, index, stock.get(index).getAsJsonObject().get("name").getAsString(), 1);
        final JsonArray found = after.getAsJsonArray("found");
        Assert.assertTrue(found != null && !found.isEmpty(), "the booster shows no cards");
        Assert.assertEquals(count(q -> q.getAssets().getCardPool().countAll()), cards + found.size());
        Assert.assertEquals(after.get("credits").getAsLong(), 100_000 - stock.get(index).getAsJsonObject().get("price").getAsLong());
    }

    // Fails if a bought deck is not added to the quest's decks with its cards. Desktop follows it with a message box, which must not reach the page
    @Test(timeOut = 120_000)
    public void aBoughtDeckJoinsTheQuestsDecks() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        credits(100_000);
        final JsonArray stock = shop(host).getAsJsonArray("stock");
        final int index = rowOf(stock, "deck", 100_000);
        if (index < 0) {
            throw new org.testng.SkipException("this shop sells no ready-made deck");
        }
        final String deck = stock.get(index).getAsJsonObject().get("name").getAsString();
        final JsonObject after = trade(host, false, index, deck, 1);
        Assert.assertFalse(after.getAsJsonArray("found").isEmpty(), "the deck shows no cards");
        Assert.assertTrue(count(q -> q.getMyDecks().contains(deck) ? 1 : 0) == 1, "the deck is not among the quest's decks");
        Assert.assertEquals(rowOf(after.getAsJsonArray("stock"), "deck", 100_000) == index
                && deck.equals(after.getAsJsonArray("stock").get(index).getAsJsonObject().get("name").getAsString()), false, "the bought deck is still for sale");
        for (final JsonObject m : host.got) {
            Assert.assertNotEquals(m.get("t").getAsString(), "hostChoice", "desktop's message box reached the page");
        }
    }

    // Fails if a sold card stays in the quest or in a deck that used it, or pays something other than the price shown
    @Test(timeOut = 120_000)
    public void aSoldCardPaysAndLeavesTheDecks() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        final PaperCard card = ownedCard(0);
        final int copies;
        synchronized (QuestDecks.LOCK) {
            copies = FModel.getQuest().getAssets().getCardPool().count(card);
            final Deck deck = new Deck("Deck shop");
            deck.getMain().add(card, copies);
            FModel.getQuest().getMyDecks().add(deck);
        }
        credits(0);
        final JsonArray mine = shop(host).getAsJsonArray("mine");
        int index = -1;
        for (int i = 0; i < mine.size(); i++) {
            final JsonObject row = mine.get(i).getAsJsonObject();
            if (row.get("name").getAsString().equals(card.getName()) && row.get("count").getAsInt() == copies && row.get("decks").getAsInt() == 1) {
                index = i;
            }
        }
        Assert.assertTrue(index >= 0, "the card and the deck that uses it are not in the list of cards to sell");
        final long price = mine.get(index).getAsJsonObject().get("price").getAsLong();
        Assert.assertTrue(price >= 1);
        final JsonObject after = trade(host, true, index, card.getName(), copies);
        Assert.assertEquals(after.get("credits").getAsLong(), price * copies);
        Assert.assertEquals(after.get("sold").getAsInt(), copies);
        Assert.assertEquals(after.get("earned").getAsLong(), price * copies);
        synchronized (QuestDecks.LOCK) {
            Assert.assertEquals(FModel.getQuest().getAssets().getCardPool().count(card), 0);
            Assert.assertEquals(FModel.getQuest().getMyDecks().get("Deck shop").getMain().count(card), 0, "the sold card is still in the deck");
        }
    }

    // Fails if selling the extras takes a copy a deck can use, or leaves one it cannot
    @Test(timeOut = 120_000)
    public void sellingTheExtrasKeepsAPlayset() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        final PaperCard card = ownedCard(0);
        final int playset;
        synchronized (QuestDecks.LOCK) {
            FModel.getQuest().getCards().addSingleCard(card, 9);
            playset = FModel.getQuestPreferences().getPrefInt(forge.gamemodes.quest.data.QuestPreferences.QPref.PLAYSET_SIZE);
        }
        credits(0);
        shop(host);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questShopSellExtras"));
        final JsonObject after = host.awaitMatching("questShop", m -> true, "selling the extras was never answered");
        Assert.assertTrue(after.get("credits").getAsLong() > 0, "the extras paid nothing");
        Assert.assertTrue(after.get("sold").getAsInt() >= 9 - playset + 1, "the page is not told how many extras were sold");
        // With the extras gone there is nothing left to sell, and the page is told so instead of being left as it was
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questShopSellExtras"));
        Assert.assertEquals(host.awaitMatching("questShop", m -> true, "selling no extras was never answered").get("sold").getAsInt(), 0);
        synchronized (QuestDecks.LOCK) {
            Assert.assertEquals(FModel.getQuest().getAssets().getCardPool().count(card), playset);
        }
    }

    // Fails if the shop trades while a quest deck is open in the editor, which would save the deck with a card that was sold
    @Test(timeOut = 120_000)
    public void theShopWaitsForTheDeckEditorToClose() throws Exception {
        final TestBrowser host = host();
        start(host, classic(name()));
        final JsonArray mine = shop(host).getAsJsonArray("mine");
        final String card = mine.get(0).getAsJsonObject().get("name").getAsString();
        final int had = owned(card);
        newDeck(host, "Deck one");
        try {
            host.got.clear();
            sessions.onMessage(host, message("questTrade", "sell", true, "index", 0, "name", card, "count", 1));
            host.awaitMatching("error", e -> true, "a card was sold while a quest deck was being edited");
            Assert.assertEquals(owned(card), had);
        } finally {
            sessions.onMessage(host, TestBrowser.action("editorClose"));
        }
    }

    /**
     * Starts a quest with a deck of forty basic lands and enough wins for its first challenge, and reads its page. Desktop offers the
     * first challenge after twice the wins a later one takes.
     */
    private JsonObject pageWithChallenges(final TestBrowser host) throws InterruptedException {
        start(host, classic(name()));
        synchronized (QuestDecks.LOCK) {
            final Deck deck = new Deck("Lands");
            deck.getMain().add(FModel.getMagicDb().getCommonCards().getCard("Forest"), 40);
            FModel.getQuest().getMyDecks().add(deck);
            FModel.getQuest().setCurrentDeck("Lands");
            FModel.getQuest().setMatchLength("1");
            while (QuestUtil.nextChallengeInWins() > 0) {
                FModel.getQuest().getAchievements().addWin();
            }
        }
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questOpen"));
        return host.awaitMatching("quests", q -> true, "the quests were never sent");
    }

    private static boolean offers(final JsonObject page, final String challenge) {
        for (final JsonElement e : page.getAsJsonObject("current").getAsJsonArray("challenges")) {
            if (e.getAsJsonObject().get("title").getAsString().equals(challenge)) {
                return true;
            }
        }
        return false;
    }

    /** Opens the first challenge on offer and waits for its match. */
    private Game challenge(final TestBrowser host) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, message("questChallenge", "index", 0));
        host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the challenge never opened its match");
        awaitPriority(host);
        return sessions.hostLobby().getHostedMatch().getGame();
    }

    // Fails if a new quest is offered a challenge it has not earned, or if the wins that earn one bring none
    @Test(timeOut = 120_000)
    public void winsUnlockAChallenge() throws Exception {
        final TestBrowser host = host();
        final JsonObject fresh = start(host, classic(name())).getAsJsonObject("current");
        Assert.assertTrue(fresh.getAsJsonArray("challenges").isEmpty(), "a quest with no wins is offered a challenge");
        Assert.assertTrue(fresh.get("challengeIn").getAsInt() > 0);
        afterDisconnecting();
        final JsonObject earned = pageWithChallenges(host).getAsJsonObject("current");
        Assert.assertEquals(earned.get("challengeIn").getAsInt(), 0);
        final JsonArray challenges = earned.getAsJsonArray("challenges");
        // Desktop's rule: one challenge for every so many wins, less the challenges already played
        Assert.assertEquals(challenges.size(), count(q -> q.getAchievements().getWin() / q.getTurnsToUnlockChallenge()), "the wins did not bring the challenges they earn");
        final JsonObject row = challenges.get(0).getAsJsonObject();
        Assert.assertFalse(row.get("title").getAsString().isEmpty());
        Assert.assertTrue(row.get("opponentLife").getAsInt() > 0);
        // The quest remembers which challenge is on offer, so reading the page again does not draw another
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questOpen"));
        final JsonObject again = host.awaitMatching("quests", q -> true, "the quests were never sent").getAsJsonObject("current");
        Assert.assertEquals(again.getAsJsonArray("challenges").get(0).getAsJsonObject().get("title").getAsString(), row.get("title").getAsString());
    }

    // Fails if a won challenge does not pay its bounty, or is offered again at once
    @Test(timeOut = 120_000)
    public void aWonChallengePaysItsBounty() throws Exception {
        final TestBrowser host = host();
        final JsonObject row = pageWithChallenges(host).getAsJsonObject("current").getAsJsonArray("challenges").get(0).getAsJsonObject();
        final long before = count(q -> (int) q.getAssets().getCredits());
        final int played = count(q -> q.getAchievements().getChallengesPlayed());
        final Game game = challenge(host);
        Player opponent = null;
        for (final Player p : game.getPlayers()) {
            if (!(p.getController() instanceof PlayerControllerHuman)) {
                opponent = p;
            }
        }
        Assert.assertNotNull(opponent);
        Assert.assertEquals(opponent.getStartingLife(), row.get("opponentLife").getAsInt(), "the opponent does not start with the life the page showed");
        host.got.clear();
        opponent.concede();
        sessions.onMessage(host, TestBrowser.action("ok"));
        host.awaitMatching("gameOver", g -> true, "the challenge never ended");
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        Assert.assertTrue(page.getAsJsonObject("result").get("won").getAsBoolean());
        Assert.assertTrue(page.getAsJsonObject("current").get("credits").getAsLong() >= before + row.get("reward").getAsLong(), "the bounty was not paid");
        Assert.assertEquals(count(q -> q.getAchievements().getChallengesPlayed()), played + 1);
        Assert.assertFalse(offers(page, row.get("title").getAsString()), "the challenge that was won is still on offer");
    }

    // Fails if walking out of a challenge costs nothing, or takes away a challenge that stays until it is won
    @Test(timeOut = 120_000)
    public void leavingAChallengeCountsAsALoss() throws Exception {
        final TestBrowser host = host();
        final JsonObject row = pageWithChallenges(host).getAsJsonObject("current").getAsJsonArray("challenges").get(0).getAsJsonObject();
        final int losses = count(q -> q.getAchievements().getLost());
        challenge(host);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject page = pageWithResult(host);
        Assert.assertTrue(page.getAsJsonObject("result").get("left").getAsBoolean());
        Assert.assertEquals(count(q -> q.getAchievements().getLost()), losses + 1);
        Assert.assertEquals(offers(page, row.get("title").getAsString()), row.get("persistent").getAsBoolean(),
                "a lost challenge is kept or dropped against its own rule");
    }

    private static JsonObject fantasy(final String name) {
        return message("questNew", "name", name, "difficulty", 1, "fantasy", true, "commander", false, "pool", "complete", "duplicates", false);
    }

    /** Asks for the bazaar, or buys from it, and waits for the bazaar that answers. */
    private JsonObject bazaar(final TestBrowser host, final String stall, final String item) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, stall == null ? TestBrowser.action("questBazaar") : message("questBazaarBuy", "stall", stall, "item", item));
        return host.awaitMatching("questBazaar", m -> true, "the bazaar was never sent");
    }

    /** The first item this stall sells whose name contains this text. */
    private static JsonObject sold(final JsonObject bazaar, final String stall, final String item) {
        for (final JsonElement s : bazaar.getAsJsonArray("stalls")) {
            if (s.getAsJsonObject().get("name").getAsString().equals(stall)) {
                for (final JsonElement i : s.getAsJsonObject().getAsJsonArray("items")) {
                    if (i.getAsJsonObject().get("name").getAsString().contains(item)) {
                        return i.getAsJsonObject();
                    }
                }
            }
        }
        throw new AssertionError(stall + " does not sell " + item);
    }

    /** Changes the quest's preparation and reads the page that answers. */
    private JsonObject prepared(final TestBrowser host, final String op, final String value) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, value == null ? message("questPrepare", "op", op) : message("questPrepare", "op", op, "value", value));
        return host.awaitMatching("quests", q -> true, "the preparation was never answered").getAsJsonObject("current");
    }

    // Fails if a Classic quest is offered the bazaar, which desktop keeps for Fantasy quests
    @Test(timeOut = 120_000)
    public void aClassicQuestHasNoBazaar() throws Exception {
        final TestBrowser host = host();
        final JsonObject standing = start(host, classic(name())).getAsJsonObject("current");
        Assert.assertTrue(standing.get("prep") == null || standing.get("prep").isJsonNull());
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questBazaar"));
        sessions.onMessage(host, TestBrowser.action("questShop"));
        host.awaitMatching("questShop", m -> true, "the shop was never sent");
        for (final JsonObject m : host.got) {
            Assert.assertNotEquals(m.get("t").getAsString(), "questBazaar", "a Classic quest was sent the bazaar");
        }
    }

    // Fails if a bazaar item is not paid for or not applied, or is sold to a quest that cannot pay
    @Test(timeOut = 120_000)
    public void aBazaarItemIsPaidForAndApplied() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        start(host, fantasy(name));
        credits(0);
        final JsonObject before = bazaar(host, null, null);
        Assert.assertEquals(before.get("life").getAsInt(), 15);
        final JsonObject elixir = sold(before, "Alchemist", "Elixir");
        host.got.clear();
        sessions.onMessage(host, message("questBazaarBuy", "stall", "Alchemist", "item", elixir.get("name").getAsString()));
        host.awaitMatching("error", e -> true, "the bazaar sold on credit");
        Assert.assertEquals(host.awaitMatching("questBazaar", m -> true, "the refusal was not answered with the bazaar").get("life").getAsInt(), 15);
        host.got.clear();
        sessions.onMessage(host, message("questBazaarBuy", "stall", "Alchemist", "item", "Something else"));
        host.awaitMatching("error", e -> true, "an item the stall does not sell was bought");
        credits(100_000);
        final JsonObject after = bazaar(host, "Alchemist", elixir.get("name").getAsString());
        Assert.assertEquals(after.get("bought").getAsString(), elixir.get("name").getAsString());
        Assert.assertEquals(after.get("credits").getAsLong(), 100_000 - elixir.get("price").getAsLong());
        Assert.assertEquals(after.get("life").getAsInt(), 16, "the elixir gave no life");
        synchronized (QuestDecks.LOCK) {
            Assert.assertEquals(QuestDataIO.loadData(save(name)).getAssets().getCredits(), after.get("credits").getAsLong(), "the purchase was not saved");
        }
    }

    // Fails if the shop does not know an item by the translated name it was listed under
    @Test(timeOut = 120_000)
    public void aBazaarItemIsBoughtInPortuguese() throws Exception {
        final TestBrowser host = host();
        start(host, fantasy(name()));
        credits(100_000);
        CardTranslation.preloadTranslation("pt-BR", ForgeConstants.LANG_DIR);
        try {
            final String elixir = sold(bazaar(host, null, null), "Alchemist", "Elixir da Vida").get("name").getAsString();
            Assert.assertEquals(bazaar(host, "Alchemist", elixir).get("bought").getAsString(), elixir);
        } finally {
            CardTranslation.preloadTranslation("en-US", ForgeConstants.LANG_DIR);
        }
    }

    // Fails if a bought pet cannot be summoned, or a pet the quest does not own can
    @Test(timeOut = 120_000)
    public void aBoughtPetCanBeSummoned() throws Exception {
        final TestBrowser host = host();
        final JsonObject fresh = start(host, fantasy(name())).getAsJsonObject("current").getAsJsonObject("prep");
        Assert.assertTrue(fresh.getAsJsonArray("pets").isEmpty());
        Assert.assertTrue(absent(fresh, "plant"), "a quest without the plant is offered it");
        credits(100_000);
        final String pet = sold(bazaar(host, null, null), "Pet Shop", "").get("name").getAsString();
        bazaar(host, "Pet Shop", pet);
        final String other = sold(bazaar(host, null, null), "Pet Shop", "").get("name").getAsString();
        JsonObject prep = prepared(host, "pet", pet).getAsJsonObject("prep");
        Assert.assertEquals(prep.get("pet").getAsString(), pet);
        Assert.assertEquals(count(q -> pet.equals(q.getSelectedPet(1)) ? 1 : 0), 1);
        if (!other.equals(pet)) {
            prep = prepared(host, "pet", other).getAsJsonObject("prep");
            Assert.assertEquals(prep.get("pet").getAsString(), pet, "a pet the quest does not own was summoned");
        }
        prep = prepared(host, "pet", null).getAsJsonObject("prep");
        Assert.assertTrue(absent(prep, "pet"));
        prep = prepared(host, "plant", "true").getAsJsonObject("prep");
        Assert.assertTrue(absent(prep, "plant"), "the plant was summoned by a quest that owns none");
        Assert.assertEquals(count(q -> q.getSelectedPet(0) == null ? 1 : 0), 1);
    }

    // Fails if a match length is allowed without its charm, or refused with it
    @Test(timeOut = 120_000)
    public void aCharmAllowsAnotherMatchLength() throws Exception {
        final TestBrowser host = host();
        final JsonObject fresh = start(host, fantasy(name())).getAsJsonObject("current");
        Assert.assertEquals(fresh.getAsJsonObject("prep").getAsJsonArray("matchLengths").toString(), "[3]");
        Assert.assertEquals(prepared(host, "matchLength", "5").get("matchLength").getAsInt(), 3, "a match of five was allowed without the charm");
        synchronized (QuestDecks.LOCK) {
            FModel.getQuest().getAssets().setItemLevel(QuestItemType.CHARM, 1);
        }
        final JsonObject charmed = prepared(host, "matchLength", "5");
        Assert.assertEquals(charmed.getAsJsonObject("prep").getAsJsonArray("matchLengths").toString(), "[3,5]");
        Assert.assertEquals(charmed.get("matchLength").getAsInt(), 5);
        Assert.assertEquals(prepared(host, "matchLength", "1").get("matchLength").getAsInt(), 5);
    }

    // Fails if the zeppelin does not draw the challenges again, or flies twice before a match
    @Test(timeOut = 120_000)
    public void theZeppelinFliesOnceToOtherChallenges() throws Exception {
        final TestBrowser host = host();
        start(host, fantasy(name()));
        synchronized (QuestDecks.LOCK) {
            while (QuestUtil.nextChallengeInWins() > 0) {
                FModel.getQuest().getAchievements().addWin();
            }
        }
        Assert.assertEquals(prepared(host, "zeppelin", null).getAsJsonObject("prep").get("zeppelin").getAsInt(), 0, "a quest without a zeppelin flew one");
        synchronized (QuestDecks.LOCK) {
            FModel.getQuest().getAssets().setItemLevel(QuestItemType.ZEPPELIN, 1);
            FModel.getQuest().getAchievements().setCurrentChallenges(new ArrayList<>(List.of("not a challenge")));
        }
        final JsonObject flown = prepared(host, "zeppelin", null);
        Assert.assertEquals(flown.getAsJsonObject("prep").get("zeppelin").getAsInt(), 2);
        Assert.assertFalse(flown.getAsJsonArray("challenges").isEmpty(), "the zeppelin found no challenges");
        // It has flown: until a match is over, asking again leaves the challenges as they are
        final JsonObject again = prepared(host, "zeppelin", null);
        Assert.assertEquals(again.getAsJsonArray("challenges").toString(), flown.getAsJsonArray("challenges").toString(), "the zeppelin flew twice");
        Assert.assertEquals(again.getAsJsonObject("prep").get("zeppelin").getAsInt(), 2);
    }

    /** Sends a change to the quests and waits for the page that answers it. */
    private JsonObject changed(final TestBrowser host, final JsonObject ask) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, ask);
        return host.awaitMatching("quests", q -> true, "the quests were never sent");
    }

    /** Sends a change that must be refused, and waits for the refusal and the page that follows it. */
    private JsonObject refused(final TestBrowser host, final JsonObject ask, final String otherwise) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, ask);
        host.awaitMatching("error", e -> true, otherwise);
        return host.awaitMatching("quests", q -> true, "the quests were never sent");
    }

    // Fails if travelling does not move the quest to the world asked for, does not save it, or takes a world that does not exist
    @Test(timeOut = 120_000)
    public void travellingMovesTheQuestToAnotherWorld() throws Exception {
        final TestBrowser host = host();
        final String name = name();
        final JsonObject fresh = start(host, classic(name)).getAsJsonObject("current");
        Assert.assertTrue(absent(fresh, "world"));
        Assert.assertFalse(fresh.get("travelLoses").getAsBoolean(), "a quest with no challenge would lose one by travelling");
        final JsonObject there = changed(host, message("questTravel", "world", "Ravnica")).getAsJsonObject("current");
        Assert.assertEquals(there.get("world").getAsString(), "Ravnica");
        Assert.assertFalse(there.getAsJsonArray("duels").isEmpty(), "the new world offers no duel");
        Assert.assertEquals(QuestDataIO.loadData(save(name)).getWorldId(), "Ravnica", "the journey was not saved");
        final JsonObject still = refused(host, message("questTravel", "world", "../Ravnica"), "a world that does not exist was travelled to").getAsJsonObject("current");
        Assert.assertEquals(still.get("world").getAsString(), "Ravnica");
        // Back to a world without cards of its own
        final JsonObject back = changed(host, message("questTravel", "world", "Main world")).getAsJsonObject("current");
        Assert.assertEquals(back.get("world").getAsString(), "Main world");
    }

    // Fails if the challenges on offer survive a journey, or if the page does not warn that they are lost. Desktop asks before it travels
    @Test(timeOut = 120_000)
    public void travellingLosesTheChallengesOnOffer() throws Exception {
        final TestBrowser host = host();
        final JsonObject earned = pageWithChallenges(host).getAsJsonObject("current");
        Assert.assertFalse(earned.getAsJsonArray("challenges").isEmpty());
        Assert.assertTrue(earned.get("travelLoses").getAsBoolean(), "the page does not warn about the challenges a journey loses");
        final JsonObject there = changed(host, message("questTravel", "world", "Ravnica")).getAsJsonObject("current");
        Assert.assertEquals(there.get("world").getAsString(), "Ravnica");
        Assert.assertTrue(there.getAsJsonArray("challenges").isEmpty(), "the challenges came along to the new world");
        Assert.assertTrue(there.get("challengeIn").getAsInt() > 0);
        Assert.assertFalse(there.get("travelLoses").getAsBoolean());
    }

    private static JsonObject inFormat(final String name) {
        return message("questNew", "name", name, "difficulty", 1, "fantasy", false, "commander", false, "pool", "format",
                "format", FModel.getFormats().getStandard().getName(), "duplicates", false);
    }

    private static boolean legal(final String set) {
        synchronized (QuestDecks.LOCK) {
            return FModel.getQuest().getMainFormat().isSetLegal(set);
        }
    }

    /** Starts a quest in a format, gives it the wins that earn an unlock, and reads the sets it is offered. */
    private JsonObject pageWithUnlock(final TestBrowser host, final String name) throws InterruptedException {
        final JsonObject fresh = start(host, inFormat(name)).getAsJsonObject("current").getAsJsonObject("unlocks");
        final int each = FModel.getQuestPreferences().getPrefInt(QPref.WINS_UNLOCK_SET);
        Assert.assertEquals(fresh.get("tokens").getAsInt(), 0, "a quest with no wins can unlock a set");
        Assert.assertEquals(fresh.get("nextIn").getAsInt(), each);
        Assert.assertTrue(fresh.getAsJsonArray("offers").isEmpty());
        synchronized (QuestDecks.LOCK) {
            for (int i = 0; i < each; i++) {
                FModel.getQuest().getAchievements().addWin();
            }
        }
        return changed(host, TestBrowser.action("questOpen")).getAsJsonObject("current").getAsJsonObject("unlocks");
    }

    // Fails if a quest that owns every card offers to unlock sets, if wins do not earn an unlock, if a set is unlocked without
    // its price being paid, or if the unlocked set does not join the format with its bonus cards
    @Test(timeOut = 120_000)
    public void winsUnlockASetForAQuestInAFormat() throws Exception {
        final TestBrowser host = host();
        Assert.assertTrue(absent(start(host, classic(name())).getAsJsonObject("current"), "unlocks"), "a quest with every card offers to unlock sets");
        afterDisconnecting();
        final String name = name();
        final JsonObject earned = pageWithUnlock(host, name);
        Assert.assertEquals(earned.get("tokens").getAsInt(), 1);
        Assert.assertFalse(earned.getAsJsonArray("offers").isEmpty(), "the unlock has no set to spend it on");
        final JsonObject offer = earned.getAsJsonArray("offers").get(0).getAsJsonObject();
        final String set = offer.get("code").getAsString();
        final int price = offer.get("price").getAsInt();
        Assert.assertFalse(legal(set));

        credits(price - 1);
        final JsonObject poor = refused(host, message("questUnlock", "code", set, "price", price), "a set was unlocked for less than its price");
        Assert.assertEquals(poor.getAsJsonObject("current").get("credits").getAsLong(), price - 1);
        Assert.assertFalse(legal(set));
        credits(price);
        refused(host, message("questUnlock", "code", set, "price", price - 1), "a set was unlocked at a price it is not offered for");
        refused(host, message("questUnlock", "code", "not a set", "price", price), "a set that is not on offer was unlocked");
        Assert.assertFalse(legal(set));

        final int cards = count(q -> q.getAssets().getCardPool().countAll());
        final JsonObject done = changed(host, message("questUnlock", "code", set, "price", price));
        final JsonObject unlocked = done.getAsJsonObject("unlocked");
        Assert.assertEquals(unlocked.get("name").getAsString(), offer.get("name").getAsString());
        Assert.assertTrue(legal(set), "the unlocked set did not join the format");
        final JsonObject after = done.getAsJsonObject("current");
        Assert.assertEquals(after.get("credits").getAsLong(), 0);
        Assert.assertEquals(after.get("cards").getAsInt(), cards + unlocked.getAsJsonArray("cards").size(), "the bonus cards did not join the quest");
        Assert.assertEquals(after.getAsJsonObject("unlocks").get("tokens").getAsInt(), 0, "the unlock was not spent");
        Assert.assertTrue(QuestDataIO.loadData(save(name)).getFormat().isSetLegal(set), "the unlocked set was not saved");
        // Its page has been read again, and the set is not announced twice
        Assert.assertTrue(absent(changed(host, TestBrowser.action("questOpen")), "unlocked"));
    }

    // Fails if a set is unlocked while a quest deck is open in the editor, whose card list was read before the bonus cards
    @Test(timeOut = 120_000)
    public void unlockingWaitsForTheDeckEditorToClose() throws Exception {
        final TestBrowser host = host();
        final JsonObject offer = pageWithUnlock(host, name()).getAsJsonArray("offers").get(0).getAsJsonObject();
        final String set = offer.get("code").getAsString();
        credits(offer.get("price").getAsLong());
        newDeck(host, "Deck one");
        try {
            host.got.clear();
            sessions.onMessage(host, message("questUnlock", "code", set, "price", offer.get("price").getAsInt()));
            host.awaitMatching("error", e -> true, "a set was unlocked while a quest deck was being edited");
            Assert.assertFalse(legal(set));
        } finally {
            sessions.onMessage(host, TestBrowser.action("editorClose"));
        }
    }

    // Fails if a set that has boosters is unlocked without its bonus cards, or if the page does not name them
    @Test(timeOut = 120_000)
    public void anUnlockedSetWithBoostersBringsBonusCards() throws Exception {
        final TestBrowser host = host();
        final String before = FModel.getQuestPreferences().getPref(QPref.UNLIMITED_UNLOCKING);
        // Every locked set is on offer, so that one with boosters is among them whatever the nearest sets are
        FModel.getQuestPreferences().setPref(QPref.UNLIMITED_UNLOCKING, "1");
        try {
            JsonObject offer = null;
            for (final JsonElement e : pageWithUnlock(host, name()).getAsJsonArray("offers")) {
                final String code = e.getAsJsonObject().get("code").getAsString();
                if (offer == null && FModel.getMagicDb().getBoosters().contains(code)) {
                    offer = e.getAsJsonObject();
                }
            }
            Assert.assertNotNull(offer, "no set with boosters is on offer");
            credits(offer.get("price").getAsLong());
            final int cards = count(q -> q.getAssets().getCardPool().countAll());
            final JsonObject done = changed(host, message("questUnlock", "code", offer.get("code").getAsString(), "price", offer.get("price").getAsInt()));
            final JsonArray bonus = done.getAsJsonObject("unlocked").getAsJsonArray("cards");
            Assert.assertFalse(bonus.isEmpty(), "the set brought no bonus cards");
            Assert.assertEquals(done.getAsJsonObject("current").get("cards").getAsInt(), cards + bonus.size());
        } finally {
            FModel.getQuestPreferences().setPref(QPref.UNLIMITED_UNLOCKING, before);
        }
    }

    /** Sends something about the draft tournaments and waits for the tournaments that answer it. */
    private JsonObject drafts(final TestBrowser host, final JsonObject ask) throws InterruptedException {
        host.got.clear();
        sessions.onMessage(host, ask);
        return host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent");
    }

    private static String mode(final JsonObject drafts) {
        return drafts.get("mode").getAsString();
    }

    /** A new quest rich enough for any tournament, and the tournaments it is offered. */
    private JsonObject tournaments(final TestBrowser host) throws InterruptedException {
        start(host, classic(name()));
        credits(100_000);
        final JsonObject offered = drafts(host, TestBrowser.action("questDrafts"));
        Assert.assertEquals(mode(offered), "select");
        Assert.assertFalse(offered.getAsJsonArray("events").isEmpty(), "a new quest is offered no tournament");
        return offered;
    }

    private static JsonObject enter(final JsonObject offered) {
        return message("questDraftEnter", "index", 0, "fee", offered.getAsJsonArray("events").get(0).getAsJsonObject().get("fee").getAsInt());
    }

    /** Enters the first tournament on offer and takes the first card of every pack. Returns the tournaments once the draft is kept. */
    private JsonObject drafted(final TestBrowser host) throws InterruptedException {
        final JsonObject offered = tournaments(host);
        host.got.clear();
        sessions.onMessage(host, enter(offered));
        host.awaitMatching("hello", h -> h.get("drafting").getAsBoolean(), "the draft never opened");
        return pickAll(host);
    }

    /** Takes the first card of every pack until the draft ends. Returns the tournaments once the draft is kept. */
    private JsonObject pickAll(final TestBrowser host) throws InterruptedException {
        int last = -1;
        // Three packs of fifteen cards in most sets, and of twenty or more in a few
        for (int picks = 0; picks < 200; picks++) {
            final int after = last;
            final JsonObject state = host.awaitMatching("draft", d -> d.get("step").getAsInt() > after
                    && (d.get("done").getAsBoolean() || d.getAsJsonArray("cards").size() > 0), "the draft stopped after " + picks + " picks");
            if (state.get("done").getAsBoolean()) {
                return host.awaitMatching("questDrafts", q -> "deck".equals(mode(q)), "the drafted deck was never kept in the quest");
            }
            last = state.get("step").getAsInt();
            sessions.onMessage(host, message("draftPick", "step", last, "index", 0));
        }
        throw new AssertionError("the draft never ended");
    }

    /** Puts forty basic lands in the tournament deck, as "Add basic lands" would. */
    private static void fortyLands() {
        synchronized (QuestDecks.LOCK) {
            FModel.getQuest().getDraftDecks().get(QuestEventDraft.DECK_NAME).getHumanDeck().getMain()
                    .add(FModel.getMagicDb().getCommonCards().getCard("Forest"), 40);
        }
    }

    /** Drafts a tournament and starts it with a deck of basic lands. Returns the tournaments with its bracket. */
    private JsonObject inTournament(final TestBrowser host) throws InterruptedException {
        drafted(host);
        fortyLands();
        final JsonObject begun = drafts(host, TestBrowser.action("questDraftBegin"));
        Assert.assertEquals(mode(begun), "active");
        return begun;
    }

    private static JsonArray bracket(final JsonObject drafts) {
        return drafts.getAsJsonObject("current").getAsJsonArray("bracket");
    }

    /** The place of the bracket the player has reached. */
    private static int reached(final JsonObject drafts) {
        int reached = -1;
        final JsonArray bracket = bracket(drafts);
        for (int i = 0; i < bracket.size(); i++) {
            if (bracket.get(i).getAsJsonObject().get("you").getAsBoolean()) {
                reached = i;
            }
        }
        return reached;
    }

    // Fails if entering a tournament does not take its fee, open its draft, keep the drafted cards in the quest and open the deck editor on them
    @Test(timeOut = 120_000)
    public void aTournamentIsEnteredAndDrafted() throws Exception {
        final TestBrowser host = host();
        final JsonObject offered = tournaments(host);
        final int fee = offered.getAsJsonArray("events").get(0).getAsJsonObject().get("fee").getAsInt();
        host.got.clear();
        sessions.onMessage(host, enter(offered));
        host.awaitMatching("hello", h -> h.get("drafting").getAsBoolean(), "the draft never opened");
        final JsonObject first = host.awaitMatching("draft", d -> d.getAsJsonArray("cards").size() > 0, "no pack was shown");
        Assert.assertEquals(first.getAsJsonArray("seats").size(), 8, "a tournament seats eight players");
        Assert.assertEquals(count(q -> (int) q.getAssets().getCredits()), 100_000 - fee, "the fee was not paid");
        final JsonObject kept = pickAll(host);
        host.awaitMatching("hello", h -> !h.get("drafting").getAsBoolean(), "the draft never closed");
        Assert.assertFalse(kept.getAsJsonObject("current").get("started").getAsBoolean());
        Assert.assertEquals(kept.get("credits").getAsLong(), 100_000 - fee);
        host.awaitMatching("editor", m -> m.has("state") && !m.get("state").isJsonNull(), "the deck editor never opened on the drafted cards");
        synchronized (QuestDecks.LOCK) {
            final DeckGroup group = FModel.getQuest().getDraftDecks().get(QuestEventDraft.DECK_NAME);
            Assert.assertTrue(group.getHumanDeck().getAllCardsInASinglePool().countAll() >= 40, "the picks were not kept");
            Assert.assertEquals(group.getAiDecks().size(), 7, "the computer players' decks were not kept");
        }
        // Too few cards in the deck: with deck legality on, the tournament does not start
        synchronized (QuestDecks.LOCK) {
            final Deck mine = FModel.getQuest().getDraftDecks().get(QuestEventDraft.DECK_NAME).getHumanDeck();
            mine.getOrCreate(DeckSection.Sideboard).addAll(mine.getMain());
            mine.getMain().clear();
        }
        FModel.getPreferences().setPref(FPref.ENFORCE_DECK_LEGALITY, true);
        try {
            host.got.clear();
            sessions.onMessage(host, TestBrowser.action("questDraftBegin"));
            host.awaitMatching("error", e -> true, "a deck with too few cards was let into the tournament");
            final JsonObject still = host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent");
            Assert.assertEquals(mode(still), "deck");
            Assert.assertFalse(absent(still.getAsJsonObject("current"), "deckProblem"), "the page does not say what is wrong with the deck");
        } finally {
            FModel.getPreferences().setPref(FPref.ENFORCE_DECK_LEGALITY, false);
        }
    }

    // Fails if leaving the draft before its last pick keeps the fee or the tournament. Desktop gives the fee back
    @Test(timeOut = 120_000)
    public void leavingTheDraftGivesTheFeeBack() throws Exception {
        final TestBrowser host = host();
        final JsonObject offered = tournaments(host);
        host.got.clear();
        sessions.onMessage(host, enter(offered));
        host.awaitMatching("draft", d -> d.getAsJsonArray("cards").size() > 0, "no pack was shown");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questDraftCancel"));
        host.awaitMatching("hello", h -> !h.get("drafting").getAsBoolean(), "the draft never closed");
        final JsonObject after = host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent");
        Assert.assertEquals(after.get("credits").getAsLong(), 100_000);
        Assert.assertNotEquals(mode(after), "deck");
        Assert.assertNotEquals(mode(after), "active");
        Assert.assertTrue(absent(after, "current"));
        Assert.assertEquals(count(q -> q.getAchievements().getCurrentDraftIndex()), -1, "the left tournament is still the quest's current one");
    }

    // Fails if a tournament can be entered for a fee other than the one shown, or by a quest that cannot pay it
    @Test(timeOut = 120_000)
    public void aTournamentIsNotEnteredForAnotherFeeOrOnCredit() throws Exception {
        final TestBrowser host = host();
        final JsonObject offered = tournaments(host);
        final int fee = offered.getAsJsonArray("events").get(0).getAsJsonObject().get("fee").getAsInt();
        host.got.clear();
        sessions.onMessage(host, message("questDraftEnter", "index", 0, "fee", fee + 1));
        host.awaitMatching("error", e -> true, "another fee was accepted");
        host.awaitMatching("questDrafts", q -> "select".equals(mode(q)), "the tournaments were never sent");
        credits(fee - 1);
        host.got.clear();
        sessions.onMessage(host, enter(offered));
        host.awaitMatching("error", e -> true, "the tournament was entered on credit");
        final JsonObject after = host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent");
        Assert.assertEquals(mode(after), "select");
        Assert.assertEquals(after.get("credits").getAsLong(), fee - 1);
        Assert.assertEquals(count(q -> q.getAchievements().getCurrentDraftIndex()), -1);
    }

    // Fails if the bracket is not the eight players, or walking out of a match does not give it to the opponent and end the tournament for the player
    @Test(timeOut = 120_000)
    public void walkingOutOfATournamentMatchForfeitsTheTournament() throws Exception {
        final TestBrowser host = host();
        final JsonObject begun = inTournament(host);
        final JsonArray bracket = bracket(begun);
        Assert.assertEquals(bracket.size(), 15);
        int players = 0;
        for (int i = 0; i < 8; i++) {
            Assert.assertFalse(absent(bracket.get(i).getAsJsonObject(), "name"), "a seat of the first round is empty");
            players += bracket.get(i).getAsJsonObject().get("you").getAsBoolean() ? 1 : 0;
        }
        Assert.assertEquals(players, 1);
        final Set<Integer> faces = new HashSet<>();
        for (int i = 0; i < 8; i++) {
            if (!bracket.get(i).getAsJsonObject().get("you").getAsBoolean()) {
                faces.add(bracket.get(i).getAsJsonObject().get("avatar").getAsInt());
            }
        }
        Assert.assertEquals(faces.size(), 7, "the computer players do not have a face each");
        final JsonObject current = begun.getAsJsonObject("current");
        Assert.assertTrue(current.get("matchesLeft").getAsBoolean());
        Assert.assertFalse(absent(current, "opponent"), "the first match has no opponent");
        final int cards = count(q -> q.getAssets().getCardPool().countAll());
        final int decks = count(q -> q.getMyDecks().size());

        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questDraftNext"));
        final JsonObject playing = host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the tournament match never opened");
        Assert.assertEquals(playing.get("questMatch").getAsString(), "tournament", "the browser is not told that walking out ends the tournament");
        awaitPriority(host);
        final Game game = sessions.hostLobby().getHostedMatch().getGame();
        Assert.assertEquals(game.getRules().getGamesPerMatch(), 3);
        Assert.assertTrue(game.getPlayers().stream().anyMatch(p -> p.getName().equals(current.get("opponent").getAsString())),
                "the match is not against the opponent the bracket named");
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject back = host.awaitMatching("hello", h -> "quest".equals(h.get("screen").getAsString()), "leaving the match did not go back to the quest");
        Assert.assertTrue(absent(back, "questMatch"));
        final JsonObject out = host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent");
        Assert.assertEquals(mode(out), "active");
        Assert.assertFalse(out.getAsJsonObject("current").get("matchesLeft").getAsBoolean(), "the player who walked out still has matches");
        Assert.assertTrue(reached(out) < 8, "the player who walked out moved on in the bracket");
        Assert.assertEquals(out.getAsJsonObject("current").get("place").getAsInt(), 4);
        Assert.assertTrue(absent(out.getAsJsonObject("current"), "opponent"));

        final JsonObject left = drafts(host, message("questDraftLeave", "keep", false));
        Assert.assertEquals(left.getAsJsonObject("prizes").get("place").getAsInt(), 4);
        Assert.assertTrue(absent(left, "current"));
        Assert.assertEquals(left.getAsJsonArray("finishes").get(3).getAsInt(), 1, "the fourth place was not counted");
        final int now = count(q -> q.getAssets().getCardPool().countAll());
        Assert.assertTrue(now > cards + 30, "the drafted cards did not join the quest's cards: " + cards + " then " + now);
        Assert.assertEquals(count(q -> q.getMyDecks().size()), decks + 1, "the tournament deck did not join the quest's decks");
        Assert.assertEquals(count(q -> q.getAchievements().getCurrentDraftIndex()), -1);
    }

    /** Gives the player's next match of the tournament to the player, as a won match does. */
    private static void winNext() {
        synchronized (QuestDecks.LOCK) {
            while (QuestDraftUtils.injectRandomMatchOutcome(false)) {
                // The matches between two computer players before the player's own
            }
            FModel.getQuest().getAchievements().getCurrentDraft().setWinner(QuestEventDraft.HUMAN);
            FModel.getQuest().save();
        }
    }

    // Fails if the champion is not paid the first place's prizes, is not asked which rare card to keep, or gets no draft token
    @Test(timeOut = 120_000)
    public void theChampionCollectsThePrizesAndADraftToken() throws Exception {
        final TestBrowser host = host();
        inTournament(host);
        winNext();
        final JsonObject second = drafts(host, TestBrowser.action("questDrafts"));
        Assert.assertTrue(reached(second) >= 8 && reached(second) < 12, "a won first match did not move the player on");
        Assert.assertEquals(second.getAsJsonObject("current").get("place").getAsInt(), 3);
        Assert.assertFalse(absent(second.getAsJsonObject("current"), "opponent"), "the second round has no opponent for the player");
        winNext();
        winNext();
        final JsonObject won = drafts(host, TestBrowser.action("questDrafts"));
        Assert.assertEquals(reached(won), 14);
        Assert.assertFalse(won.getAsJsonObject("current").get("matchesLeft").getAsBoolean());
        final long credits = won.get("credits").getAsLong();

        host.got.clear();
        sessions.onMessage(host, message("questDraftLeave", "keep", false));
        JsonObject left = null;
        final Set<Integer> answered = new HashSet<>();
        for (int i = 0; i < 600 && left == null; i++) {
            for (final JsonObject m : new ArrayList<>(host.got)) {
                final String type = m.get("t").getAsString();
                if ("hostChoice".equals(type) && answered.add(m.get("id").getAsInt())) {
                    final JsonObject reply = message("hostChoice", "id", m.get("id").getAsInt());
                    final JsonArray first = new JsonArray();
                    first.add(0);
                    reply.add("value", first);
                    sessions.onMessage(host, reply);
                }
                if ("questDrafts".equals(type)) {
                    left = m;
                }
            }
            Thread.sleep(100);
        }
        Assert.assertNotNull(left, "the prizes were never paid");
        Assert.assertEquals(answered.size(), 1, "the champion was not asked which rare card to keep");
        Assert.assertEquals(left.getAsJsonObject("prizes").get("place").getAsInt(), 1);
        Assert.assertFalse(left.getAsJsonObject("prizes").getAsJsonArray("rewards").isEmpty());
        Assert.assertEquals(left.get("tokens").getAsInt(), 1, "the champion got no draft token");
        Assert.assertEquals(left.getAsJsonArray("finishes").get(0).getAsInt(), 1);
        Assert.assertTrue(left.get("credits").getAsLong() > credits, "the champion was paid no credits");
        Assert.assertFalse(left.getAsJsonArray("formats").isEmpty(), "a quest with a token is offered no format to spend it on");

        // The token buys a tournament of a format on offer, and of no other
        final int offered = left.getAsJsonArray("events").size();
        host.got.clear();
        sessions.onMessage(host, message("questDraftToken", "format", "No such format"));
        host.awaitMatching("error", e -> true, "a token was spent on a format that does not exist");
        Assert.assertEquals(host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent").get("tokens").getAsInt(), 1);
        final JsonObject spent = drafts(host, message("questDraftToken", "format", left.getAsJsonArray("formats").get(0).getAsString()));
        Assert.assertEquals(spent.get("tokens").getAsInt(), 0);
        Assert.assertEquals(spent.getAsJsonArray("events").size(), offered + 1, "the token bought no tournament");
    }

    // Fails if a tournament match that is won does not move the player on in the bracket, or is recorded twice when the player leaves the table
    @Test(timeOut = 120_000)
    public void aWonTournamentMatchMovesThePlayerOn() throws Exception {
        final TestBrowser host = host();
        inTournament(host);
        host.got.clear();
        sessions.onMessage(host, TestBrowser.action("questDraftNext"));
        host.awaitMatching("hello", h -> "playing".equals(h.get("screen").getAsString()), "the tournament match never opened");
        Game last = null;
        for (int won = 0; won < 2; won++) {
            final Game before = last;
            awaitTrue(() -> sessions.hostLobby() != null && sessions.hostLobby().getHostedMatch() != null
                    && sessions.hostLobby().getHostedMatch().getGame() != before, "the next game never started");
            awaitPriority(host);
            final Game game = sessions.hostLobby().getHostedMatch().getGame();
            last = game;
            host.got.clear();
            for (final Player p : game.getPlayers()) {
                if (!(p.getController() instanceof PlayerControllerHuman)) {
                    p.concede();
                }
            }
            sessions.onMessage(host, TestBrowser.action("ok"));
            host.awaitMatching("gameOver", g -> true, "the game never ended");
            if (won == 0) {
                host.got.clear();
                sessions.onMessage(host, message("nextGame", "decision", "CONTINUE"));
            }
        }
        sessions.onMessage(host, TestBrowser.action("leave"));
        final JsonObject after = host.awaitMatching("questDrafts", q -> true, "the tournaments were never sent");
        final int reached = reached(after);
        Assert.assertTrue(reached >= 8 && reached < 12, "the won match did not move the player to the second round: " + reached);
        Assert.assertTrue(after.getAsJsonObject("current").get("matchesLeft").getAsBoolean());
        Assert.assertEquals(after.getAsJsonObject("current").get("place").getAsInt(), 3);
    }
}
