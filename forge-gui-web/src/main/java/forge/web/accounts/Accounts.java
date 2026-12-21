package forge.web.accounts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import forge.util.IHasForgeLog;
import forge.localinstance.properties.ForgeConstants;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * The players' accounts (Forja-Mágica): a name and a password for each friend, so each one keeps their own progress. Accounts are
 * kept in accounts.json under the user folder's web-accounts folder, and each has a folder of its own there for its data. Passwords
 * are stored only as salted PBKDF2 hashes.
 */
public final class Accounts implements IHasForgeLog {
    public static final int MAX_NAME = 24;
    public static final int MIN_PASSWORD = 6;
    public static final int MAX_PASSWORD = 128;
    /** OWASP's 2023 advice for PBKDF2 with SHA-256. A check takes a fraction of a second, which only matters to someone guessing. */
    private static final int ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;
    private static final String FILE = "accounts.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile Accounts shared;

    /** An account as the rest of the server sees it, without its password. */
    public record Account(String id, String name, boolean admin, long created) {
    }

    /** One line of accounts.json. */
    private static final class Stored {
        String id;
        String name;
        String salt;
        String hash;
        int iterations;
        boolean admin;
        long created;

        Account account() {
            return new Account(id, name, admin, created);
        }
    }

    private static final class StoredFile {
        List<Stored> accounts = new ArrayList<>();
    }

    private final Path dir;
    private final List<Stored> accounts = new ArrayList<>();
    /** Checked against when a name is unknown, so that a wrong name takes as long as a wrong password and names cannot be found by timing. */
    private final Stored decoy;

    /** The accounts of this Forge's user folder. */
    public static Accounts shared() {
        Accounts a = shared;
        if (a == null) {
            synchronized (Accounts.class) {
                a = shared;
                if (a == null) {
                    a = new Accounts(Paths.get(ForgeConstants.USER_DIR, "web-accounts"));
                    shared = a;
                }
            }
        }
        return a;
    }

    public Accounts(final Path dir) {
        this.dir = dir;
        decoy = hashed("decoy", "decoy", newPassword(), false);
        load();
    }

    /** The folder where accounts.json and each account's own folder are kept. */
    public Path dir() {
        return dir;
    }

    /** The folder where this account's own data is kept. It is created when the account is. */
    public Path dataDir(final Account account) {
        return dir.resolve(account.id());
    }

    private synchronized void load() {
        final Path file = dir.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            final StoredFile read = GSON.fromJson(in, StoredFile.class);
            if (read != null && read.accounts != null) {
                for (final Stored s : read.accounts) {
                    if (s != null && s.id != null && s.id.matches("[0-9a-f]{16}") && s.name != null && s.salt != null && s.hash != null && s.iterations > 0) {
                        accounts.add(s);
                    }
                }
            }
        } catch (final IOException | JsonParseException e) {
            netLog.error(e, "Could not read the accounts in {}", file);
        }
    }

    private void save() throws IOException {
        Files.createDirectories(dir);
        final StoredFile out = new StoredFile();
        out.accounts = accounts;
        final Path tmp = dir.resolve(FILE + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
            GSON.toJson(out, w);
        }
        try {
            Files.move(tmp, dir.resolve(FILE), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (final AtomicMoveNotSupportedException e) {
            Files.move(tmp, dir.resolve(FILE), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public synchronized boolean isEmpty() {
        return accounts.isEmpty();
    }

    public synchronized List<Account> list() {
        final List<Account> list = new ArrayList<>();
        for (final Stored s : accounts) {
            list.add(s.account());
        }
        list.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return list;
    }

    public synchronized Account byId(final String id) {
        for (final Stored s : accounts) {
            if (s.id.equals(id)) {
                return s.account();
            }
        }
        return null;
    }

    public synchronized Account byName(final String name) {
        final Stored s = stored(name);
        return s == null ? null : s.account();
    }

    private Stored stored(final String name) {
        if (name == null) {
            return null;
        }
        final String wanted = name.trim();
        for (final Stored s : accounts) {
            if (s.name.equalsIgnoreCase(wanted)) {
                return s;
            }
        }
        return null;
    }

    /** The account whose name and password these are, or null. */
    public Account check(final String name, final String password) {
        final Stored s;
        synchronized (this) {
            s = stored(name);
        }
        // The hash is worked out outside the lock, so one slow check does not hold up the others
        final Stored against = s == null ? decoy : s;
        final boolean matches = password != null && password.length() <= MAX_PASSWORD
                && MessageDigest.isEqual(hash(password, Base64.getDecoder().decode(against.salt), against.iterations),
                        Base64.getDecoder().decode(against.hash));
        return s != null && matches ? s.account() : null;
    }

    /** Why a name cannot be an account's, as a language key, or null if it can. */
    public synchronized String nameProblem(final String name, final Account except) {
        final String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            return "lblWebAccountNameEmpty";
        }
        if (trimmed.length() > MAX_NAME || trimmed.chars().anyMatch(Character::isISOControl)) {
            return "lblWebAccountNameBad";
        }
        final Stored same = stored(trimmed);
        return same != null && (except == null || !same.id.equals(except.id())) ? "lblWebAccountNameTaken" : null;
    }

    /** Why a password cannot be used, as a language key, or null if it can. */
    public static String passwordProblem(final String password) {
        if (password == null || password.length() < MIN_PASSWORD) {
            return "lblWebAccountPasswordShort";
        }
        return password.length() > MAX_PASSWORD ? "lblWebAccountPasswordLong" : null;
    }

    /** Makes an account and its folder. The first account is always an admin, because someone must be able to manage the rest. */
    public synchronized Account create(final String name, final String password, final boolean admin) throws IOException {
        final String problem = nameProblem(name, null);
        final String weak = passwordProblem(password);
        if (problem != null || weak != null) {
            throw new IllegalArgumentException(problem != null ? problem : weak);
        }
        String id;
        do {
            final byte[] b = new byte[8];
            RANDOM.nextBytes(b);
            id = HexFormat.of().formatHex(b);
        } while (byId(id) != null);
        final Stored s = hashed(id, name.trim(), password, admin || accounts.isEmpty());
        accounts.add(s);
        try {
            save();
            Files.createDirectories(dir.resolve(id));
        } catch (final IOException e) {
            accounts.remove(s);
            throw e;
        }
        netLog.info("Account {} created{}.", s.name, s.admin ? " as admin" : "");
        return s.account();
    }

    public synchronized void setPassword(final Account account, final String password) throws IOException {
        final String weak = passwordProblem(password);
        if (weak != null) {
            throw new IllegalArgumentException(weak);
        }
        final int at = indexOf(account);
        final Stored before = accounts.get(at);
        accounts.set(at, hashed(before.id, before.name, password, before.admin));
        accounts.get(at).created = before.created;
        try {
            save();
        } catch (final IOException e) {
            accounts.set(at, before);
            throw e;
        }
    }

    /** Takes an account off the list. Its folder is kept, so its data is not lost by a slip. The last admin cannot be removed. */
    public synchronized void remove(final Account account) throws IOException {
        final int at = indexOf(account);
        final Stored s = accounts.get(at);
        if (s.admin && accounts.stream().filter(a -> a.admin).count() == 1) {
            throw new IllegalArgumentException("lblWebAccountLastAdmin");
        }
        accounts.remove(at);
        try {
            save();
        } catch (final IOException e) {
            accounts.add(at, s);
            throw e;
        }
        netLog.info("Account {} removed.", s.name);
    }

    /** Makes an account an admin or takes that away. The last admin stays one. */
    public synchronized void setAdmin(final Account account, final boolean admin) throws IOException {
        final int at = indexOf(account);
        final Stored s = accounts.get(at);
        if (s.admin && !admin && accounts.stream().filter(a -> a.admin).count() == 1) {
            throw new IllegalArgumentException("lblWebAccountLastAdmin");
        }
        final boolean before = s.admin;
        s.admin = admin;
        try {
            save();
        } catch (final IOException e) {
            s.admin = before;
            throw e;
        }
    }

    private int indexOf(final Account account) {
        for (int i = 0; i < accounts.size(); i++) {
            if (accounts.get(i).id.equals(account.id())) {
                return i;
            }
        }
        throw new IllegalArgumentException("lblWebAccountUnknown");
    }

    private static Stored hashed(final String id, final String name, final String password, final boolean admin) {
        final byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        final Stored s = new Stored();
        s.id = id;
        s.name = name;
        s.salt = Base64.getEncoder().encodeToString(salt);
        s.iterations = ITERATIONS;
        s.hash = Base64.getEncoder().encodeToString(hash(password, salt, ITERATIONS));
        s.admin = admin;
        s.created = System.currentTimeMillis();
        return s;
    }

    private static byte[] hash(final String password, final byte[] salt, final int iterations) {
        final PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, HASH_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (final GeneralSecurityException e) {
            throw new IllegalStateException(e);
        } finally {
            spec.clearPassword();
        }
    }

    /** A random password, for the decoy. */
    private static String newPassword() {
        final byte[] b = new byte[18];
        RANDOM.nextBytes(b);
        return Base64.getEncoder().encodeToString(b);
    }
}
