package forge.web.accounts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;
import forge.util.IHasForgeLog;
import forge.util.storage.IStorage;
import forge.web.accounts.Accounts.Account;
import forge.web.deck.DeckCatalog;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Trades between two accounts (Forja-Mágica). One account offers some of its cards and whole collection decks, and asks for some of
 * the other's cards. The other accepts or refuses it later, from its own collection page, so the two need not be online together.
 * The offers are kept in trades.json, next to accounts.json. A trade moves the cards only when it is accepted, and only if both
 * accounts still own everything it names; a deck goes with the cards it uses, and leaves its giver's collection decks.
 */
public final class Trades implements IHasForgeLog {
    /** Held while a trade is checked and carried out, and while the offers are read or changed. */
    public static final Object LOCK = new Object();
    private static final String FILE = "trades.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final int MAX_OPEN = 20;

    /** Copies of one printing of a card. */
    public record Line(String name, String set, int count) {
    }

    /** An offer from one account to another. from and to are account ids. decks are names of the giver's collection decks. */
    public record Trade(String id, String from, String to, List<Line> give, List<Line> want, List<String> decks, long created) {
    }

    private final Accounts accounts;

    public Trades(final Accounts accounts) {
        this.accounts = accounts;
    }

    private Path file() {
        return accounts.dir().resolve(FILE);
    }

    /** Every open offer. Read under LOCK. */
    public List<Trade> all() {
        synchronized (LOCK) {
            final Path f = file();
            if (!Files.isRegularFile(f)) {
                return new ArrayList<>();
            }
            try (Reader in = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                final List<Trade> read = GSON.fromJson(in, new TypeToken<List<Trade>>() { }.getType());
                return read == null ? new ArrayList<>() : new ArrayList<>(read);
            } catch (final IOException | JsonParseException e) {
                netLog.error(e, "Could not read the trades in {}", f);
                return new ArrayList<>();
            }
        }
    }

    private void save(final List<Trade> trades) throws IOException {
        Files.createDirectories(accounts.dir());
        final Path tmp = accounts.dir().resolve(FILE + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(trades, w);
        }
        Files.move(tmp, file(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** The open offers an account made or received. */
    public List<Trade> of(final Account account) {
        final List<Trade> out = new ArrayList<>();
        for (final Trade t : all()) {
            if (t.from().equals(account.id()) || t.to().equals(account.id())) {
                out.add(t);
            }
        }
        return out;
    }

    /**
     * Makes an offer. Returns the key of the problem, or null when the offer was made. The giver must own what it gives when it offers;
     * it is checked again when the offer is accepted.
     */
    public String offer(final Account from, final Account to, final List<Line> give, final List<Line> want, final List<String> decks) throws IOException {
        if (to == null || to.id().equals(from.id())) {
            return "lblWebTradeNoFriend";
        }
        if (give.isEmpty() && want.isEmpty() && decks.isEmpty()) {
            return "lblWebTradeEmpty";
        }
        synchronized (LOCK) {
            final List<Trade> trades = all();
            if (trades.stream().filter(t -> t.from().equals(from.id())).count() >= MAX_OPEN) {
                return "lblWebTradeTooMany";
            }
            if (cardsOf(Collection.of(accounts, from), give, deckCards(from, decks)) == null) {
                return "lblWebTradeYouLack";
            }
            if (cardsOf(Collection.of(accounts, to), want, Map.of()) == null) {
                return "lblWebTradeTheyLack";
            }
            trades.add(new Trade(UUID.randomUUID().toString(), from.id(), to.id(), List.copyOf(give), List.copyOf(want), List.copyOf(decks),
                    System.currentTimeMillis()));
            save(trades);
            return null;
        }
    }

    /** Takes back an offer the account made, or refuses one it received. */
    public void drop(final Account account, final String id) throws IOException {
        synchronized (LOCK) {
            final List<Trade> trades = all();
            if (trades.removeIf(t -> t.id().equals(id) && (t.from().equals(account.id()) || t.to().equals(account.id())))) {
                save(trades);
            }
        }
    }

    /**
     * Accepts an offer the account received: the cards and decks change hands, and the offer closes. Returns the key of the problem,
     * or null when the trade was made. An offer either account can no longer pay for stays open, so it can still be refused.
     */
    public String accept(final Account me, final String id) throws IOException {
        synchronized (LOCK) {
            final List<Trade> trades = all();
            final Trade trade = trades.stream().filter(t -> t.id().equals(id) && t.to().equals(me.id())).findFirst().orElse(null);
            if (trade == null) {
                return "lblWebTradeGone";
            }
            final Account from = accounts.byId(trade.from());
            if (from == null) {
                trades.remove(trade);
                save(trades);
                return "lblWebTradeGone";
            }
            final Collection giver = Collection.of(accounts, from);
            final Collection taker = Collection.of(accounts, me);
            final List<Deck> decks = new ArrayList<>();
            synchronized (DeckCatalog.DECKS) {
                final IStorage<Deck> folder = AccountDecks.collectionFolder(accounts, from);
                for (final String name : trade.decks()) {
                    final Deck d = folder.get(name);
                    if (d == null) {
                        return "lblWebTradeDeckGone";
                    }
                    decks.add(d);
                }
            }
            final List<PaperCard> given = cardsOf(giver, trade.give(), deckCards(decks));
            if (given == null) {
                return "lblWebTradeTheyLackNow";
            }
            final List<PaperCard> taken = cardsOf(taker, trade.want(), Map.of());
            if (taken == null) {
                return "lblWebTradeYouLackNow";
            }
            // Both sides were checked under LOCK, and nothing but a trade takes cards out of a collection
            if (!giver.takeCards(given)) {
                return "lblWebTradeTheyLackNow";
            }
            if (!taker.takeCards(taken)) {
                giver.add(given);
                return "lblWebTradeYouLackNow";
            }
            giver.add(taken);
            taker.add(given);
            synchronized (DeckCatalog.DECKS) {
                final IStorage<Deck> mine = AccountDecks.collectionFolder(accounts, me);
                final IStorage<Deck> theirs = AccountDecks.collectionFolder(accounts, from);
                for (final Deck d : decks) {
                    mine.add(new Deck(d, mine.contains(d.getName()) ? CollectionDecks.freeName(mine) : d.getName()));
                    theirs.delete(d.getName());
                }
            }
            trades.remove(trade);
            save(trades);
            return null;
        }
    }

    private List<Deck> decksOf(final Account account, final List<String> names) {
        final List<Deck> out = new ArrayList<>();
        synchronized (DeckCatalog.DECKS) {
            final IStorage<Deck> folder = AccountDecks.collectionFolder(accounts, account);
            for (final String n : names) {
                final Deck d = folder.get(n);
                if (d != null) {
                    out.add(d);
                }
            }
        }
        return out;
    }

    private Map<String, Integer> deckCards(final Account account, final List<String> names) {
        final List<Deck> found = decksOf(account, names);
        return found.size() < names.size() ? null : deckCards(found);
    }

    /** How many copies of each card, by name, decks use, in all their sections. Basic lands are free, so they are left out. */
    static Map<String, Integer> deckCards(final List<Deck> decks) {
        final Map<String, Integer> used = new HashMap<>();
        for (final Deck d : decks) {
            for (final Map.Entry<DeckSection, CardPool> section : d) {
                for (final Map.Entry<PaperCard, Integer> e : section.getValue()) {
                    if (!e.getKey().getRules().getType().isBasicLand()) {
                        used.merge(e.getKey().getName(), e.getValue(), Integer::sum);
                    }
                }
            }
        }
        return used;
    }

    /**
     * The owned printings that pay for some lines and for some cards by name, or null when the collection lacks any. A card by name is
     * paid with printings the lines did not take, the first ones found.
     */
    static List<PaperCard> cardsOf(final Collection collection, final List<Line> lines, final Map<String, Integer> byName) {
        if (byName == null) {
            return null;
        }
        final CardPool left = collection.cards();
        final List<PaperCard> out = new ArrayList<>();
        for (final Line line : lines) {
            if (line.count() <= 0) {
                return null;
            }
            int need = line.count();
            for (final PaperCard c : List.copyOf(left.toFlatList())) {
                if (need > 0 && c.getName().equals(line.name()) && c.getEdition().equals(line.set())) {
                    out.add(c);
                    left.remove(c, 1);
                    need--;
                }
            }
            if (need > 0) {
                return null;
            }
        }
        for (final Map.Entry<String, Integer> want : byName.entrySet()) {
            int need = want.getValue();
            for (final PaperCard c : List.copyOf(left.toFlatList())) {
                if (need > 0 && c.getName().equals(want.getKey())) {
                    out.add(c);
                    left.remove(c, 1);
                    need--;
                }
            }
            if (need > 0) {
                return null;
            }
        }
        return out;
    }
}
