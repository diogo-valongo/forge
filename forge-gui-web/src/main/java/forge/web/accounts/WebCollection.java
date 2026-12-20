package forge.web.accounts;

import forge.card.CardEdition;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.storage.IStorage;
import forge.web.accounts.Accounts.Account;
import forge.web.deck.DeckCatalog;
import forge.web.deck.DeckWorkspace;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.CollectionDeck;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.ToBrowser.CollectionDeckRow;
import forge.web.protocol.ToBrowser.CollectionPage;
import forge.web.protocol.ToBrowser.ErrorMessage;
import forge.web.protocol.ToBrowser.PackRow;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The collection commands of one browser's session (Forja-Mágica). Only a logged-in host has a collection here, because the host's
 * decks are the ones the table plays with.
 */
public final class WebCollection implements IHasForgeLog {
    public static final Commands<WebCollection> COMMANDS = new Commands<WebCollection>()
            .on(Plain.collectionOpen, (c, ch, x) -> c.send(ch))
            .on(CollectionDeck.class, WebCollection::deck);

    private final Accounts accounts;
    private final Supplier<Account> account;
    private final BooleanSupplier host;
    private final DeckWorkspace decks;

    public WebCollection(final Accounts accounts, final Supplier<Account> account, final BooleanSupplier host, final DeckWorkspace decks) {
        this.accounts = accounts;
        this.account = account;
        this.host = host;
        this.decks = decks;
    }

    /** The collection of this session's account while it holds the host's seat, or null. */
    public Collection collection() {
        final Account a = account.get();
        return a != null && host.getAsBoolean() ? Collection.of(accounts, a) : null;
    }

    private Collection mine(final BrowserChannel channel) {
        final Collection c = collection();
        if (c == null) {
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionNeedsAccount")));
        }
        return c;
    }

    void send(final BrowserChannel channel) {
        final Collection c = mine(channel);
        if (c != null) {
            channel.send(page(account.get(), c));
        }
    }

    static CollectionPage page(final Account account, final Collection c) {
        final var cards = c.cards();
        final List<PackRow> packs = new ArrayList<>();
        for (final Map.Entry<String, Integer> e : c.packs().entrySet()) {
            packs.add(new PackRow(e.getKey(), packName(e.getKey()), e.getValue()));
        }
        final List<CollectionDeckRow> rows = new ArrayList<>();
        synchronized (DeckCatalog.DECKS) {
            for (final Deck d : CollectionDecks.folder()) {
                rows.add(new CollectionDeckRow(d.getName(), size(d)));
            }
        }
        rows.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return new CollectionPage(account.name(), cards.countAll(), cards.countDistinct(), packs, rows);
    }

    /** What the page calls a kind of pack. A booster of an edition is named after the edition. */
    static String packName(final String kind) {
        if (kind.startsWith("booster:")) {
            final CardEdition edition = FModel.getMagicDb().getEditions().get(kind.substring("booster:".length()));
            if (edition != null) {
                return Localizer.getInstance().getMessage("lblWebCollectionBoosterOf", edition.getName());
            }
        }
        return kind;
    }

    private void deck(final BrowserChannel channel, final CollectionDeck command) {
        final Collection c = mine(channel);
        if (c == null) {
            return;
        }
        final IStorage<Deck> folder = CollectionDecks.folder();
        switch (command.op()) {
            case "create" -> {
                final Deck fresh;
                synchronized (DeckCatalog.DECKS) {
                    fresh = new Deck(CollectionDecks.freeName(folder));
                    folder.add(fresh);
                }
                decks.openCollectionDeck(fresh, c, channel);
            }
            case "open" -> {
                final Deck saved;
                synchronized (DeckCatalog.DECKS) {
                    saved = command.name() == null ? null : folder.get(command.name());
                }
                if (saved == null) {
                    channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionDeckGone", String.valueOf(command.name()))));
                } else {
                    decks.openCollectionDeck(saved, c, channel);
                }
            }
            case "delete" -> {
                synchronized (DeckCatalog.DECKS) {
                    if (command.name() != null && folder.contains(command.name())) {
                        folder.delete(command.name());
                    }
                }
                channel.send(page(account.get(), c));
            }
            default -> netLog.warn("Unknown collection deck op {}", command.op());
        }
    }

    /** How many cards a deck plays with: every section but the sideboard. */
    static int size(final Deck deck) {
        int n = 0;
        for (final var section : deck) {
            if (section.getKey() != DeckSection.Sideboard) {
                n += section.getValue().countAll();
            }
        }
        return n;
    }
}
