package forge.web.accounts;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import forge.util.IHasForgeLog;
import forge.web.accounts.Accounts.Account;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Who is logged in (Forja-Mágica). A login is a random key kept in a cookie. Only a hash of each key is kept, in logins.json next to
 * the accounts, so logins last across restarts and a copy of the file lets nobody in. Wrong passwords from one address are slowed down.
 */
public final class Logins implements IHasForgeLog {
    /** How long a login lasts. A friend logs in again after this. */
    public static final long LIFETIME_MILLIS = TimeUnit.DAYS.toMillis(30);
    private static final String FILE = "logins.json";
    /** Wrong passwords allowed from one address before it must wait. */
    private static final int FREE_TRIES = 5;
    private static final long FIRST_WAIT_MILLIS = TimeUnit.MINUTES.toMillis(1);
    private static final long LONGEST_WAIT_MILLIS = TimeUnit.MINUTES.toMillis(15);
    /** Addresses whose failures are tracked at once. Past this, the oldest records are dropped. */
    private static final int MOST_TRACKED = 1000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Gson GSON = new Gson();

    private static volatile Logins shared;

    /** A browser's login: its account, and the key in its cookie. */
    public record Who(Account account, String key) {
    }

    private static final class Login {
        String account;
        long expires;
    }

    private static final class Failures {
        int count;
        long until;
        long last;
    }

    private final Accounts accounts;
    private final Path file;
    /** Logins by the hash of their key. */
    private final Map<String, Login> logins = new HashMap<>();
    private final Map<String, Failures> failures = new HashMap<>();

    public static Logins shared() {
        Logins l = shared;
        if (l == null) {
            synchronized (Logins.class) {
                l = shared;
                if (l == null) {
                    l = new Logins(Accounts.shared());
                    shared = l;
                }
            }
        }
        return l;
    }

    public Logins(final Accounts accounts) {
        this.accounts = accounts;
        this.file = accounts.dir().resolve(FILE);
        load();
    }

    public Accounts accounts() {
        return accounts;
    }

    private synchronized void load() {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            final Map<?, ?> read = GSON.fromJson(in, Map.class);
            if (read != null) {
                for (final Map.Entry<?, ?> e : read.entrySet()) {
                    if (e.getKey() instanceof String hash && e.getValue() instanceof Map<?, ?> v
                            && v.get("account") instanceof String id && v.get("expires") instanceof Number expires) {
                        final Login login = new Login();
                        login.account = id;
                        login.expires = expires.longValue();
                        logins.put(hash, login);
                    }
                }
            }
        } catch (final IOException | JsonParseException e) {
            netLog.error(e, "Could not read the logins in {}", file);
        }
    }

    private void save() {
        final long now = System.currentTimeMillis();
        logins.values().removeIf(l -> l.expires < now);
        try {
            Files.createDirectories(file.getParent());
            final Path tmp = file.resolveSibling(FILE + ".tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(logins, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException e) {
            // The login still works until the server stops
            netLog.error(e, "Could not save the logins in {}", file);
        }
    }

    /** How long this address must wait before it may try a password again, or 0. */
    public synchronized long waitMillis(final String address) {
        final Failures f = failures.get(address);
        return f == null ? 0 : Math.max(0, f.until - System.currentTimeMillis());
    }

    /**
     * Checks a name and password from an address. Returns the new login's key, or null when they are wrong or the address must wait.
     */
    public String logIn(final String address, final String name, final String password) {
        if (waitMillis(address) > 0) {
            return null;
        }
        final Account account = accounts.check(name, password);
        synchronized (this) {
            if (account == null) {
                failed(address);
                return null;
            }
            failures.remove(address);
            return newLogin(account);
        }
    }

    /** Forgets the wrong passwords counted for an address or other source, after a right one. */
    public synchronized void succeeded(final String address) {
        failures.remove(address);
    }

    /** Starts a login for an account without a password, as when the admin's own browser logs in after making the first account. */
    public synchronized String newLogin(final Account account) {
        final byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        final String key = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        final Login login = new Login();
        login.account = account.id();
        login.expires = System.currentTimeMillis() + LIFETIME_MILLIS;
        logins.put(hash(key), login);
        save();
        return key;
    }

    /** Counts a wrong password from an address, or from anything else that is guessed at, such as the host password. */
    public synchronized void failed(final String address) {
        if (failures.size() >= MOST_TRACKED && !failures.containsKey(address)) {
            failures.entrySet().stream().min((a, b) -> Long.compare(a.getValue().last, b.getValue().last))
                    .ifPresent(oldest -> failures.remove(oldest.getKey()));
        }
        final Failures f = failures.computeIfAbsent(address, a -> new Failures());
        f.count++;
        f.last = System.currentTimeMillis();
        if (f.count >= FREE_TRIES) {
            // Each further failure doubles the wait, up to a quarter of an hour
            final long wait = Math.min(LONGEST_WAIT_MILLIS, FIRST_WAIT_MILLIS << Math.min(10, f.count - FREE_TRIES));
            f.until = f.last + wait;
            netLog.warn("Wrong passwords from {}: {} in a row. It waits {} s.", address, f.count, wait / 1000);
        }
    }

    /** The account a login key belongs to, or null when the key is unknown, has expired or its account was removed. */
    public Account account(final String key) {
        if (key == null || key.isEmpty() || key.length() > 64) {
            return null;
        }
        final String id;
        synchronized (this) {
            final Login login = logins.get(hash(key));
            if (login == null || login.expires < System.currentTimeMillis()) {
                return null;
            }
            id = login.account;
        }
        return accounts.byId(id);
    }

    public synchronized void logOut(final String key) {
        if (key != null && logins.remove(hash(key)) != null) {
            save();
        }
    }

    /** Ends every login of an account, as when its password is changed or it is removed. keep, when not null, is a login that stays. */
    public synchronized void logOutEverywhere(final Account account, final String keep) {
        final String kept = keep == null ? null : hash(keep);
        if (logins.entrySet().removeIf(e -> e.getValue().account.equals(account.id()) && !e.getKey().equals(kept))) {
            save();
        }
    }

    private static String hash(final String key) {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
