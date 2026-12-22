package forge.web.accounts;

import forge.deck.Deck;
import forge.util.storage.IStorage;

import forge.localinstance.properties.ForgeConstants;
import forge.model.CardCollections;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.web.accounts.Accounts.Account;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Each account's own decks (Forja-Mágica). The host's decks are Forge's decks, so while an account holds the host's seat Forge uses
 * the decks in that account's folder instead of the user's. An admin's folder starts as a copy of the user's decks, so the owner keeps
 * the decks made before accounts existed, and is given the decks later put in the user's folder each time Forge starts. A friend's starts empty.
 */
public final class AccountDecks implements IHasForgeLog {
    /** The user's deck files that an admin's account has already been given, one path on each line. */
    private static final String SEEN = "copied-decks.txt";
    private static final Map<String, CardCollections> BY_ACCOUNT = new ConcurrentHashMap<>();

    private AccountDecks() {
    }

    /** Uses this account's decks, or the user's when account is null. */
    public static void use(final Accounts accounts, final Account account) {
        FModel.useDecks(account == null ? null : decks(accounts, account));
    }

    /** An account's decks, whether or not it holds the host's seat. They are the same objects the host uses while it holds it. */
    public static CardCollections decks(final Accounts accounts, final Account account) {
        return BY_ACCOUNT.computeIfAbsent(account.id(), id -> open(dir(accounts, account), account.admin()));
    }

    /** The folder of an account's collection decks. */
    public static IStorage<Deck> collectionFolder(final Accounts accounts, final Account account) {
        final IStorage<Deck> constructed = decks(accounts, account).getConstructed();
        final IStorage<Deck> found = constructed.tryGetFolder(CollectionDecks.FOLDER);
        return found != null ? found : constructed.getFolderOrCreate(CollectionDecks.FOLDER);
    }

    public static Path dir(final Accounts accounts, final Account account) {
        return accounts.dataDir(account).resolve("decks");
    }

    private static CardCollections open(final Path dir, final boolean copyUsers) {
        if (!Files.isDirectory(dir)) {
            try {
                Files.createDirectories(dir);
                if (copyUsers) {
                    copy(Paths.get(ForgeConstants.DECK_BASE_DIR), dir);
                    remember(seen(Paths.get(ForgeConstants.DECK_BASE_DIR)), dir);
                }
            } catch (final IOException e) {
                netLog.error(e, "Could not set up the decks in {}", dir);
            }
        }
        if (copyUsers) {
            try {
                takeNew(Paths.get(ForgeConstants.DECK_BASE_DIR), dir);
            } catch (final IOException e) {
                netLog.error(e, "Could not look for new decks for {}", dir);
            }
        }
        try {
            // Forge reads a folder of decks only when it loads the decks, so the collection's folder must exist before then
            Files.createDirectories(dir.resolve("constructed").resolve(CollectionDecks.FOLDER));
        } catch (final IOException e) {
            netLog.error(e, "Could not make the collection's deck folder in {}", dir);
        }
        return new CardCollections(dir.toString());
    }

    /**
     * Copies the decks put in the user's folder since the last time, so a file dropped there reaches the owner's account. A deck already
     * offered once is not copied again, or a deck deleted from the account would come back.
     */
    static void takeNew(final Path from, final Path to) throws IOException {
        final Path list = to.resolve(SEEN);
        final Set<String> known = new TreeSet<>();
        if (Files.exists(list)) {
            known.addAll(Files.readAllLines(list, StandardCharsets.UTF_8));
        } else {
            // An account from before this list was kept. The decks older than the account were copied when it was made
            final FileTime made = Files.readAttributes(to, BasicFileAttributes.class).creationTime();
            for (final String file : seen(from)) {
                final BasicFileAttributes f = Files.readAttributes(from.resolve(file), BasicFileAttributes.class);
                if (f.lastModifiedTime().compareTo(made) <= 0 && f.creationTime().compareTo(made) <= 0) {
                    known.add(file);
                }
            }
        }
        for (final String file : seen(from)) {
            final Path target = to.resolve(file);
            if (known.contains(file)) {
                continue;
            }
            try {
                if (!Files.exists(target)) {
                    Files.createDirectories(target.getParent());
                    Files.copy(from.resolve(file), target);
                }
                known.add(file);
            } catch (final IOException e) {
                netLog.warn("Could not copy the deck {}: {}", file, e.toString());
            }
        }
        remember(known, to);
    }

    /** The deck files in a folder, as paths within it with "/" on every system. */
    private static Set<String> seen(final Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return Set.of();
        }
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).map(f -> dir.relativize(f).toString().replace('\\', '/'))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    private static void remember(final Set<String> files, final Path dir) throws IOException {
        Files.write(dir.resolve(SEEN), files, StandardCharsets.UTF_8);
    }

    /** Copies a folder's files and folders into another. A file that cannot be copied is logged and skipped. */
    private static void copy(final Path from, final Path to) throws IOException {
        if (!Files.isDirectory(from)) {
            return;
        }
        try (Stream<Path> files = Files.walk(from)) {
            files.forEach(f -> {
                final Path target = to.resolve(from.relativize(f).toString());
                try {
                    if (Files.isDirectory(f)) {
                        Files.createDirectories(target);
                    } else if (!Files.exists(target)) {
                        Files.copy(f, target);
                    }
                } catch (final IOException e) {
                    netLog.warn("Could not copy the deck {}: {}", f, e.toString());
                }
            });
        }
    }
}
