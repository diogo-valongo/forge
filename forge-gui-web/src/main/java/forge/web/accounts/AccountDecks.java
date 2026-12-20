package forge.web.accounts;

import forge.deck.Deck;
import forge.util.storage.IStorage;

import forge.localinstance.properties.ForgeConstants;
import forge.model.CardCollections;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.web.accounts.Accounts.Account;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Each account's own decks (Forja-Mágica). The host's decks are Forge's decks, so while an account holds the host's seat Forge uses
 * the decks in that account's folder instead of the user's. An admin's folder starts as a copy of the user's decks, so the owner keeps
 * the decks made before accounts existed. A friend's starts empty.
 */
public final class AccountDecks implements IHasForgeLog {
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
                }
            } catch (final IOException e) {
                netLog.error(e, "Could not set up the decks in {}", dir);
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
