package forge.web.quest;

import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.QuestSpellShop;
import forge.gamemodes.quest.QuestUtilCards;
import forge.item.BoosterBox;
import forge.item.BoosterPack;
import forge.item.FatPack;
import forge.item.InventoryItem;
import forge.item.PaperCard;
import forge.item.PreconDeck;
import forge.item.TournamentPack;
import forge.itemmanager.IItemManager;
import forge.util.ItemPool;
import forge.util.Localizer;
import forge.web.protocol.ToBrowser.QuestCatalogCard;
import forge.web.protocol.ToBrowser.QuestCatalogPage;
import forge.web.protocol.ToBrowser.QuestShopItem;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The current quest's card shop for the web GUI (Forja-Mágica). Buying and selling run desktop's own shop logic
 * ({@link QuestSpellShop}), which is written against desktop's two card lists. Here those lists are stand-ins that only note what
 * the logic puts into them. Every method is called with the quests' lock held.
 */
final class QuestCardShop {
    /** What the page was last sent, so that the page names an item by its place in these lists. */
    private List<Map.Entry<InventoryItem, Integer>> stock = List.of();
    private List<Map.Entry<InventoryItem, Integer>> mine = List.of();

    /** How many cards a page of the full catalog holds. */
    static final int CATALOG_PAGE = 60;
    /**
     * Every card a quest may hold, by name and edition. It is the same for every quest, so it is sorted once. An entry holds the
     * printings of one card in one edition, which differ only in their art.
     */
    private static List<List<PaperCard>> everyCard;

    /**
     * A page of the full catalog, as desktop's shop lists under "See full catalog": every card, for reading only. A quest with a
     * format lists only that format's cards, because its shop sells no others.
     */
    QuestCatalogPage catalog(final QuestController quest, final String query, final int offset) {
        if (everyCard == null) {
            final List<List<PaperCard>> all = new ArrayList<>();
            PaperCard last = null;
            for (final PaperCard card : quest.getAllAllowedCards().sorted(Comparator.comparing(PaperCard::getName, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(PaperCard::getEdition).thenComparing(PaperCard::getArtIndex)).toList()) {
                if (last == null || !last.getName().equals(card.getName()) || !last.getEdition().equals(card.getEdition())) {
                    all.add(new ArrayList<>());
                }
                all.get(all.size() - 1).add(card);
                last = card;
            }
            everyCard = all;
        }
        final String words = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        final Predicate<PaperCard> allowed = quest.getFormat() == null ? c -> true : quest.getFormat().getFilterPrinted();
        final int from = Math.max(0, offset);
        final List<QuestCatalogCard> rows = new ArrayList<>();
        int total = 0;
        for (final List<PaperCard> arts : everyCard) {
            final PaperCard card = arts.get(0);
            if (!(words.isEmpty() || card.getName().toLowerCase(Locale.ROOT).contains(words) || card.getEdition().equalsIgnoreCase(words))
                    || !allowed.test(card)) {
                continue;
            }
            if (total >= from && rows.size() < CATALOG_PAGE) {
                int owned = 0;
                int stock = 0;
                for (final PaperCard art : arts) {
                    owned += quest.getCards().getCardpool().count(art);
                    stock += quest.getCards().getShopList().count(art);
                }
                rows.add(new QuestCatalogCard(card.getName(), card.getRarity().name(), card.getEdition(), card.getImageKey(false),
                        QuestSpellShop.getCardValue(card), owned, stock));
            }
            total++;
        }
        return new QuestCatalogPage(words, total, from, rows);
    }

    /** The shop's stock: packs and decks first, then cards by name. */
    List<QuestShopItem> stock(final QuestController quest) {
        final List<Map.Entry<InventoryItem, Integer>> entries = new ArrayList<>();
        quest.getCards().getShopList().forEach(entries::add);
        entries.sort(Comparator.<Map.Entry<InventoryItem, Integer>, Integer>comparing(e -> e.getKey() instanceof PaperCard ? 1 : 0)
                .thenComparing(e -> e.getKey().getName(), String.CASE_INSENSITIVE_ORDER));
        stock = entries;
        final List<QuestShopItem> rows = new ArrayList<>();
        for (final Map.Entry<InventoryItem, Integer> e : entries) {
            rows.add(row(e.getKey(), e.getValue(), QuestSpellShop.getCardValue(e.getKey()), 0));
        }
        return rows;
    }

    /** The quest's own cards, each with what the shop pays for one copy and how many of the quest's decks use it. */
    List<QuestShopItem> mine(final QuestController quest) {
        final double factor = QuestSpellShop.updateMultiplier();
        final int most = quest.getCards().getSellPriceLimit();
        final Map<PaperCard, Integer> used = new HashMap<>();
        for (final Deck deck : quest.getMyDecks()) {
            final CardPool all = new CardPool();
            for (final Map.Entry<DeckSection, CardPool> section : deck) {
                all.addAll(section.getValue());
            }
            for (final Map.Entry<PaperCard, Integer> e : all) {
                used.merge(e.getKey(), 1, Integer::sum);
            }
        }
        final List<Map.Entry<InventoryItem, Integer>> entries = new ArrayList<>();
        for (final Map.Entry<PaperCard, Integer> e : quest.getCards().getCardpool()) {
            entries.add(Map.entry(e.getKey(), e.getValue()));
        }
        entries.sort(Comparator.comparing(e -> e.getKey().getName(), String.CASE_INSENSITIVE_ORDER));
        mine = entries;
        final List<QuestShopItem> rows = new ArrayList<>();
        for (final Map.Entry<InventoryItem, Integer> e : entries) {
            // Desktop's selling price: a share of the value, never over the limit and never under one credit
            rows.add(row(e.getKey(), e.getValue(), Math.max(Math.min((int) (factor * QuestSpellShop.getCardValue(e.getKey())), most), 1),
                    used.getOrDefault(e.getKey(), 0)));
        }
        return rows;
    }

    private static QuestShopItem row(final InventoryItem item, final int count, final int price, final int decks) {
        if (item instanceof PaperCard card) {
            return new QuestShopItem(card.getName(), "card", card.getRarity().name(), card.getEdition(), card.isFoil(), card.getImageKey(false), null,
                    price, count, decks);
        }
        final String kind = item instanceof PreconDeck ? "deck" : item instanceof BoosterPack ? "booster" : item instanceof TournamentPack ? "tournament"
                : item instanceof FatPack ? "bundle" : item instanceof BoosterBox ? "box" : "other";
        // Desktop says so before the player pays: the cards the player hides are left out of a bought deck
        final String note = item instanceof PreconDeck deck && QuestUtilCards.hasHiddenCards(deck.getDeck())
                ? Localizer.getInstance().getMessage("lblPurchaseHasHiddenCards") : null;
        return new QuestShopItem(item.getName(), kind, null, null, false, item.getImageKey(false), note, price, count, decks);
    }

    /** The item the page means, when it is still at that place in the list the page was sent. */
    private static Map.Entry<InventoryItem, Integer> at(final List<Map.Entry<InventoryItem, Integer>> list, final int index, final String name,
            final int count) {
        if (index < 0 || index >= list.size() || !list.get(index).getKey().getName().equals(name) || count < 1 || count > list.get(index).getValue()) {
            return null;
        }
        return list.get(index);
    }

    /**
     * The stock item the page means, when the shop still has that many. The lists the page was sent can be older than a duel, which
     * restocks the shop, or than another quest being opened.
     */
    private Map.Entry<InventoryItem, Integer> stocked(final QuestController quest, final int index, final String name, final int count) {
        final Map.Entry<InventoryItem, Integer> item = at(stock, index, name, count);
        return item == null || quest.getCards().getShopList().count(item.getKey()) < count ? null : item;
    }

    /** What count copies of a stock item cost, or -1 when the page's list is out of date. */
    long cost(final QuestController quest, final int index, final String name, final int count) {
        final Map.Entry<InventoryItem, Integer> item = stocked(quest, index, name, count);
        return item == null ? -1 : (long) count * QuestSpellShop.getCardValue(item.getKey());
    }

    /**
     * Buys copies of a stock item, which the quest can pay for. Returns the cards a pack or a deck put into the quest, none for a
     * card, or null when the page's list is out of date.
     */
    List<String> buy(final QuestController quest, final int index, final String name, final int count) {
        final Map.Entry<InventoryItem, Integer> item = stocked(quest, index, name, count);
        if (item == null) {
            return null;
        }
        final ItemPool<InventoryItem> wanted = new ItemPool<>(InventoryItem.class);
        wanted.add(item.getKey(), count);
        final ItemPool<InventoryItem> gained = new ItemPool<>(InventoryItem.class);
        if (item.getKey() instanceof PreconDeck precon) {
            // Desktop's logic follows a deck with a message box in English, and asks first when the player hides some of its cards.
            // The page says both itself, so a deck is bought with the steps that logic takes around its boxes
            final int value = QuestSpellShop.getCardValue(precon);
            for (int i = 0; i < count; i++) {
                final Deck added = quest.getCards().buyPreconDeck(precon, value);
                if (added != null) {
                    gained.addAllOfType(added.getMain());
                }
            }
            quest.getCards().removeFromShop(wanted);
        } else {
            QuestSpellShop.buy(wanted, list(null, null), list(null, gained), false);
        }
        final List<String> names = new ArrayList<>();
        if (!(item.getKey() instanceof PaperCard)) {
            for (final Map.Entry<InventoryItem, Integer> e : gained) {
                for (int i = 0; i < e.getValue(); i++) {
                    names.add(e.getKey().getName());
                }
            }
            names.sort(String.CASE_INSENSITIVE_ORDER);
        }
        return names;
    }

    /** Sells copies of one of the quest's cards. Returns false when the page's list is out of date. */
    boolean sell(final QuestController quest, final int index, final String name, final int count) {
        final Map.Entry<InventoryItem, Integer> item = at(mine, index, name, count);
        if (item == null || quest.getCards().getCardpool().count((PaperCard) item.getKey()) < count) {
            return false;
        }
        QuestSpellShop.updateMultiplier();
        final ItemPool<InventoryItem> going = new ItemPool<>(InventoryItem.class);
        going.add(item.getKey(), count);
        QuestSpellShop.sell(going, list(null, null), list(null, null), false);
        return true;
    }

    /** Sells every copy beyond a playset, as desktop's "Sell all extras" does. */
    void sellExtras(final QuestController quest) {
        QuestSpellShop.updateMultiplier();
        final ItemPool<InventoryItem> owned = new ItemPool<>(InventoryItem.class);
        for (final Map.Entry<PaperCard, Integer> e : quest.getCards().getCardpool()) {
            owned.add(e.getKey(), e.getValue());
        }
        QuestSpellShop.sellExtras(list(null, null), list(owned, null));
    }

    /**
     * A stand-in for one of desktop's card lists. The shop logic only reads its pool and adds or removes items, so that is all it
     * answers: pool is what it holds, and added notes what is put in. Either may be null.
     */
    @SuppressWarnings("unchecked")
    private static IItemManager<InventoryItem> list(final ItemPool<InventoryItem> pool, final ItemPool<InventoryItem> added) {
        return (IItemManager<InventoryItem>) Proxy.newProxyInstance(QuestCardShop.class.getClassLoader(), new Class<?>[] { IItemManager.class },
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getPool":
                            return pool == null ? new ItemPool<>(InventoryItem.class) : pool;
                        case "addItems":
                            if (added != null) {
                                added.addAll((Iterable<Map.Entry<InventoryItem, Integer>>) args[0]);
                            }
                            return null;
                        default:
                            final Class<?> type = method.getReturnType();
                            if (type == boolean.class) {
                                return false;
                            }
                            return type.isPrimitive() && type != void.class ? 0 : null;
                    }
                });
    }
}
