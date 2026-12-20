package forge.web.accounts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import forge.deck.CardPool;
import forge.item.PaperCard;
import forge.util.IHasForgeLog;
import forge.web.accounts.Accounts.Account;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An account's collection (Forja-Mágica): the cards it got from packs and rewards, and the packs it has not opened yet. The cards are
 * kept as a card list in collection.txt and the packs in packs.json, in the account's folder. Each deck of the collection may use as
 * many copies of a card as the account owns, as MTG Arena counts them: decks do not take cards from each other.
 */
public final class Collection implements IHasForgeLog {
    private static final String CARDS = "collection.txt";
    private static final String PACKS = "packs.json";
    /** Holds the colour of the starting deck, once the account chose it. */
    private static final String STARTER = "starter.txt";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<String, Collection> BY_ACCOUNT = new ConcurrentHashMap<>();

    private final Path dir;
    private final CardPool cards;
    /** Unopened packs: how many of each kind, by the kind's id (see forge.web.collection). Kept in the order they arrived. */
    private final LinkedHashMap<String, Integer> packs = new LinkedHashMap<>();

    public static Collection of(final Accounts accounts, final Account account) {
        return BY_ACCOUNT.computeIfAbsent(account.id(), id -> new Collection(accounts.dataDir(account)));
    }

    public Collection(final Path dir) {
        this.dir = dir;
        CardPool read = new CardPool();
        final Path file = dir.resolve(CARDS);
        if (Files.isRegularFile(file)) {
            try {
                read = CardPool.fromCardList(Files.readAllLines(file, StandardCharsets.UTF_8));
            } catch (final IOException | RuntimeException e) {
                netLog.error(e, "Could not read the collection in {}", file);
            }
        }
        cards = read;
        final Path packFile = dir.resolve(PACKS);
        if (Files.isRegularFile(packFile)) {
            try (Reader in = Files.newBufferedReader(packFile, StandardCharsets.UTF_8)) {
                final Map<?, ?> stored = GSON.fromJson(in, Map.class);
                if (stored != null) {
                    stored.forEach((k, v) -> {
                        if (k instanceof String kind && v instanceof Number n && n.intValue() > 0) {
                            packs.put(kind, n.intValue());
                        }
                    });
                }
            } catch (final IOException | JsonParseException e) {
                netLog.error(e, "Could not read the packs in {}", packFile);
            }
        }
    }

    /** A copy of the owned cards. */
    public synchronized CardPool cards() {
        final CardPool copy = new CardPool();
        copy.addAll(cards);
        return copy;
    }

    public synchronized void add(final Iterable<PaperCard> got) throws IOException {
        for (final PaperCard c : got) {
            cards.add(c);
        }
        saveCards();
    }

    /** Takes cards out of the collection, all or none. Returns false, changing nothing, when it lacks any of them. */
    public synchronized boolean takeCards(final java.util.Collection<PaperCard> given) throws IOException {
        final Map<PaperCard, Integer> wanted = new LinkedHashMap<>();
        for (final PaperCard c : given) {
            wanted.merge(c, 1, Integer::sum);
        }
        for (final Map.Entry<PaperCard, Integer> e : wanted.entrySet()) {
            if (cards.count(e.getKey()) < e.getValue()) {
                return false;
            }
        }
        wanted.forEach(cards::remove);
        saveCards();
        return true;
    }

    /** Unopened packs, by kind, in the order they arrived. */
    public synchronized Map<String, Integer> packs() {
        return new LinkedHashMap<>(packs);
    }

    public synchronized int packCount() {
        return packs.values().stream().mapToInt(Integer::intValue).sum();
    }

    public synchronized void addPacks(final String kind, final int count) throws IOException {
        if (count <= 0) {
            return;
        }
        packs.merge(kind, count, Integer::sum);
        savePacks();
    }

    /** Takes one pack of a kind to open it. Returns false when there is none. */
    public synchronized boolean takePack(final String kind) throws IOException {
        final Integer have = packs.get(kind);
        if (have == null || have <= 0) {
            return false;
        }
        if (have == 1) {
            packs.remove(kind);
        } else {
            packs.put(kind, have - 1);
        }
        savePacks();
        return true;
    }

    /** Whether the account already chose its starting deck. */
    public synchronized boolean starterChosen() {
        return Files.exists(dir.resolve(STARTER));
    }

    /** Adds a starting deck's cards, once. Returns false when the account had already chosen one. */
    public synchronized boolean takeStarter(final String color, final Iterable<PaperCard> got) throws IOException {
        if (starterChosen()) {
            return false;
        }
        write(STARTER, color + "\n");
        add(got);
        return true;
    }

    private void saveCards() throws IOException {
        final List<String> lines = new ArrayList<>();
        final String list = cards.toCardList("\n");
        if (!list.isEmpty()) {
            lines.addAll(List.of(list.split("\n")));
        }
        write(CARDS, String.join("\n", lines) + "\n");
    }

    private void savePacks() throws IOException {
        write(PACKS, GSON.toJson(packs));
    }

    private void write(final String name, final String text) throws IOException {
        Files.createDirectories(dir);
        final Path tmp = dir.resolve(name + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            w.write(text);
        }
        Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
    }
}
