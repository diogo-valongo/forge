package forge.web.accounts;

import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Logins.Who;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.AccountAdmin;
import forge.web.protocol.FromBrowser.AccountCreate;
import forge.web.protocol.FromBrowser.AccountPassword;
import forge.web.protocol.FromBrowser.AccountRemove;
import forge.web.protocol.FromBrowser.AccountReset;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.ToBrowser.AccountList;
import forge.web.protocol.ToBrowser.AccountRow;
import forge.web.protocol.ToBrowser.ErrorMessage;
import forge.web.protocol.ToBrowser.Notice;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * The account commands of one browser's session (Forja-Mágica). The machine's own browser and admin accounts manage every account.
 * Any logged-in player may change their own password. Kept apart from the upstream module's classes, so syncing touches little.
 */
public final class WebAccounts implements IHasForgeLog {
    public static final Commands<WebAccounts> COMMANDS = new Commands<WebAccounts>()
            .on(Plain.accountsList, (a, ch, c) -> a.ifManager(ch, () -> ch.send(a.list())))
            .on(AccountCreate.class, (a, ch, c) -> a.ifManager(ch, () -> a.create(ch, c)))
            .on(AccountReset.class, (a, ch, c) -> a.ifManager(ch, () -> a.reset(ch, c)))
            .on(AccountRemove.class, (a, ch, c) -> a.ifManager(ch, () -> a.remove(ch, c)))
            .on(AccountAdmin.class, (a, ch, c) -> a.ifManager(ch, () -> a.admin(ch, c)))
            .on(AccountPassword.class, WebAccounts::ownPassword);

    private final Logins logins;
    private final boolean onThisMachine;
    /** The session's login, which can change when the browser comes back logged in to another account. */
    private final Supplier<Who> who;

    public WebAccounts(final Logins logins, final boolean onThisMachine, final Supplier<Who> who) {
        this.logins = logins;
        this.onThisMachine = onThisMachine;
        this.who = who;
    }

    /** Whether this browser may manage the accounts: it is on this machine, or logged in to an admin account that still is one. */
    public boolean manages() {
        if (onThisMachine) {
            return true;
        }
        final Account current = current();
        return current != null && current.admin();
    }

    /** The account as it is now, since an admin may have changed it after this browser logged in. */
    public Account current() {
        final Who w = who.get();
        return w == null ? null : logins.accounts().byId(w.account().id());
    }

    private void ifManager(final BrowserChannel channel, final Runnable action) {
        if (!manages()) {
            channel.send(error("lblWebAccountNotAllowed"));
            return;
        }
        synchronized (Accounts.class) {
            action.run();
        }
    }

    AccountList list() {
        final Account me = current();
        final List<AccountRow> rows = new ArrayList<>();
        for (final Account a : logins.accounts().list()) {
            rows.add(new AccountRow(a.name(), a.admin(), a.created(), me != null && me.id().equals(a.id())));
        }
        return new AccountList(rows);
    }

    private void create(final BrowserChannel channel, final AccountCreate c) {
        if (attempt(channel, () -> logins.accounts().create(c.name(), c.password(), c.admin()))) {
            done(channel, "lblWebAccountCreated", c.name().trim());
        }
    }

    private void reset(final BrowserChannel channel, final AccountReset c) {
        final Account target = logins.accounts().byName(c.name());
        if (target == null) {
            channel.send(error("lblWebAccountUnknown"));
        } else if (attempt(channel, () -> logins.accounts().setPassword(target, c.password()))) {
            logins.logOutEverywhere(target, sameAccount(target) ? who.get().key() : null);
            done(channel, "lblWebAccountPasswordReset", target.name());
        }
    }

    private void remove(final BrowserChannel channel, final AccountRemove c) {
        final Account target = logins.accounts().byName(c.name());
        if (target == null) {
            channel.send(error("lblWebAccountUnknown"));
        } else if (sameAccount(target)) {
            // Removing the account in use would lock the admin out in the middle of a page
            channel.send(error("lblWebAccountNotYourself"));
        } else if (attempt(channel, () -> logins.accounts().remove(target))) {
            logins.logOutEverywhere(target, null);
            done(channel, "lblWebAccountRemoved", target.name());
        }
    }

    private void admin(final BrowserChannel channel, final AccountAdmin c) {
        final Account target = logins.accounts().byName(c.name());
        if (target == null) {
            channel.send(error("lblWebAccountUnknown"));
        } else if (sameAccount(target) && !c.admin() && !onThisMachine) {
            channel.send(error("lblWebAccountNotYourself"));
        } else if (attempt(channel, () -> logins.accounts().setAdmin(target, c.admin()))) {
            done(channel, c.admin() ? "lblWebAccountMadeAdmin" : "lblWebAccountNoLongerAdmin", target.name());
        }
    }

    private void ownPassword(final BrowserChannel channel, final AccountPassword c) {
        final Account me = current();
        if (me == null) {
            channel.send(error("lblWebAccountNotLoggedIn"));
            return;
        }
        // The current password is asked for, so a browser left logged in cannot be used to take the account over
        final String source = "account:" + me.id();
        final long wait = logins.waitMillis(source);
        if (wait > 0) {
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebLoginWait", (wait + 999) / 1000)));
            return;
        }
        if (logins.accounts().check(me.name(), c.current()) == null) {
            logins.failed(source);
            channel.send(error("lblWebAccountWrongPassword"));
            return;
        }
        logins.succeeded(source);
        if (attempt(channel, () -> logins.accounts().setPassword(me, c.password()))) {
            logins.logOutEverywhere(me, who.get().key());
            channel.send(new Notice(Localizer.getInstance().getMessage("lblWebAccountPasswordChanged"), null, false));
        }
    }

    private boolean sameAccount(final Account target) {
        final Who w = who.get();
        return w != null && w.account().id().equals(target.id());
    }

    private interface Change {
        void run() throws IOException;
    }

    /** Runs a change of the accounts. A rule it breaks, or a disk that fails, is shown to the browser. Returns whether it was made. */
    private boolean attempt(final BrowserChannel channel, final Change change) {
        try {
            change.run();
            return true;
        } catch (final IllegalArgumentException e) {
            channel.send(error(e.getMessage()));
        } catch (final IOException e) {
            netLog.error(e, "Could not save the accounts");
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebAccountSaveFailed", String.valueOf(e.getMessage()))));
        }
        return false;
    }

    private void done(final BrowserChannel channel, final String key, final String name) {
        channel.send(list());
        channel.send(new Notice(Localizer.getInstance().getMessage(key, name), null, false));
    }

    private static ErrorMessage error(final String key) {
        return new ErrorMessage(Localizer.getInstance().getMessage(key, Accounts.MIN_PASSWORD, Accounts.MAX_NAME));
    }
}
