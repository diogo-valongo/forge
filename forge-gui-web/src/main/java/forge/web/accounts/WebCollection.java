package forge.web.accounts;

import forge.card.CardEdition;
import forge.deck.CardPool;
import forge.item.BoosterPack;
import forge.item.PaperCard;
import forge.web.images.Foil;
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
import forge.web.protocol.FromBrowser.CollectionOpenPack;
import forge.web.protocol.FromBrowser.CollectionStarter;
import forge.web.protocol.FromBrowser.TradeAnswer;
import forge.web.protocol.FromBrowser.TradeCard;
import forge.web.protocol.FromBrowser.TradeDraftAsk;
import forge.web.protocol.FromBrowser.TradeOffer;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.ToBrowser.CollectionDeckRow;
import forge.web.protocol.ToBrowser.CollectionPage;
import forge.web.protocol.ToBrowser.ErrorMessage;
import forge.web.protocol.ToBrowser.OpenedCard;
import forge.web.protocol.ToBrowser.PackOpened;
import forge.web.protocol.ToBrowser.PackReward;
import forge.web.protocol.ToBrowser.PackRow;
import forge.web.protocol.ToBrowser.StarterRow;
import forge.web.protocol.ToBrowser.OwnedCard;
import forge.web.protocol.ToBrowser.TradeDraft;
import forge.web.protocol.ToBrowser.TradeLineView;
import forge.web.protocol.ToBrowser.TradeRow;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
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
            .on(CollectionDeck.class, WebCollection::deck)
            .on(CollectionOpenPack.class, WebCollection::openPack)
            .on(CollectionStarter.class, WebCollection::starter)
            .on(TradeDraftAsk.class, WebCollection::tradeDraft)
            .on(TradeOffer.class, WebCollection::tradeOffer)
            .on(TradeAnswer.class, WebCollection::tradeAnswer);

    private final Accounts accounts;
    private final Supplier<Account> account;
    private final BooleanSupplier host;
    private final DeckWorkspace decks;
    private final Trades trades;

    public WebCollection(final Accounts accounts, final Supplier<Account> account, final BooleanSupplier host, final DeckWorkspace decks) {
        this.accounts = accounts;
        this.account = account;
        this.host = host;
        this.decks = decks;
        this.trades = new Trades(accounts);
    }

    /** The collection of this session's account while it holds the host's seat, or null. */
    public Collection collection() {
        final Account a = account.get();
        return a != null && host.getAsBoolean() ? Collection.of(accounts, a) : null;
    }

    /** The collection of this session's account, host or not. Only the host edits decks, because the editor works on the host's decks. */
    private Collection own() {
        final Account a = account.get();
        return a == null ? null : Collection.of(accounts, a);
    }

    private Collection mine(final BrowserChannel channel) {
        final Collection c = own();
        if (c == null) {
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionNeedsAccount")));
        }
        return c;
    }

    void send(final BrowserChannel channel) {
        final Collection c = mine(channel);
        if (c != null) {
            channel.send(page(c));
        }
    }

    private CollectionPage page(final Collection c) {
        return page(accounts, trades, account.get(), c, host.getAsBoolean());
    }

    static CollectionPage page(final Accounts accounts, final Trades trades, final Account account, final Collection c, final boolean editable) {
        final var cards = c.cards();
        final List<PackRow> packs = new ArrayList<>();
        for (final Map.Entry<String, Integer> e : c.packs().entrySet()) {
            packs.add(new PackRow(e.getKey(), packName(e.getKey()), e.getValue()));
        }
        final List<CollectionDeckRow> rows = new ArrayList<>();
        synchronized (DeckCatalog.DECKS) {
            for (final Deck d : AccountDecks.collectionFolder(accounts, account)) {
                rows.add(new CollectionDeckRow(d.getName(), size(d)));
            }
        }
        rows.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        final List<StarterRow> starters = new ArrayList<>();
        if (!c.starterChosen()) {
            for (final String color : StarterDecks.COLORS) {
                final Deck d = StarterDecks.of(color);
                if (d != null) {
                    starters.add(new StarterRow(color, d.getName()));
                }
            }
        }
        final List<String> friends = new ArrayList<>();
        for (final Account a : accounts.list()) {
            if (!a.id().equals(account.id())) {
                friends.add(a.name());
            }
        }
        final List<TradeRow> open = new ArrayList<>();
        for (final Trades.Trade t : trades.of(account)) {
            final boolean incoming = t.to().equals(account.id());
            final Account other = accounts.byId(incoming ? t.from() : t.to());
            open.add(new TradeRow(t.id(), incoming, other == null ? "?" : other.name(), views(t.give()), t.decks(), views(t.want())));
        }
        return new CollectionPage(account.name(), cards.countAll(), cards.countDistinct(), packs, rows, starters, editable, friends, open);
    }

    private static List<TradeLineView> views(final List<Trades.Line> lines) {
        return lines.stream().map(l -> new TradeLineView(l.name(), l.set(), l.count())).toList();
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
        if (!"delete".equals(command.op()) && !host.getAsBoolean()) {
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionDecksHostOnly")));
            return;
        }
        final IStorage<Deck> folder = AccountDecks.collectionFolder(accounts, account.get());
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
                channel.send(page(c));
            }
            default -> netLog.warn("Unknown collection deck op {}", command.op());
        }
    }

    private void tradeDraft(final BrowserChannel channel, final TradeDraftAsk command) {
        final Collection c = mine(channel);
        final Account other = accounts.byName(command.to());
        if (c == null || other == null || other.id().equals(account.get().id())) {
            return;
        }
        final List<String> names = new ArrayList<>();
        synchronized (DeckCatalog.DECKS) {
            for (final Deck d : AccountDecks.collectionFolder(accounts, account.get())) {
                names.add(d.getName());
            }
        }
        names.sort(String::compareToIgnoreCase);
        channel.send(new TradeDraft(other.name(), owned(c), names, owned(Collection.of(accounts, other))));
    }

    /** A collection's printings, by name. */
    static List<OwnedCard> owned(final Collection c) {
        final List<OwnedCard> out = new ArrayList<>();
        for (final Map.Entry<PaperCard, Integer> e : c.cards()) {
            final PaperCard p = e.getKey();
            out.add(new OwnedCard(p.getName(), p.getEdition(), p.getRarity(), e.getValue(), Foil.key(p)));
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()) != 0 ? a.name().compareToIgnoreCase(b.name()) : a.set().compareTo(b.set()));
        return out;
    }

    private static List<Trades.Line> lines(final List<TradeCard> cards) {
        return cards == null ? List.of() : cards.stream().filter(x -> x.count() > 0).map(x -> new Trades.Line(x.name(), x.set(), x.count())).toList();
    }

    private void tradeOffer(final BrowserChannel channel, final TradeOffer command) {
        final Collection c = mine(channel);
        if (c == null) {
            return;
        }
        final String problem;
        try {
            problem = trades.offer(account.get(), accounts.byName(command.to()), lines(command.give()), lines(command.want()),
                    command.decks() == null ? List.of() : command.decks());
        } catch (final IOException e) {
            netLog.error(e, "Could not save a trade");
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionSaveFailed")));
            return;
        }
        if (problem != null) {
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage(problem)));
        }
        channel.send(page(c));
    }

    private void tradeAnswer(final BrowserChannel channel, final TradeAnswer command) {
        final Collection c = mine(channel);
        if (c == null) {
            return;
        }
        try {
            if ("accept".equals(command.op())) {
                final String problem = trades.accept(account.get(), command.id());
                if (problem != null) {
                    channel.send(new ErrorMessage(Localizer.getInstance().getMessage(problem)));
                }
            } else {
                trades.drop(account.get(), command.id());
            }
        } catch (final IOException e) {
            netLog.error(e, "Could not carry out a trade");
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionSaveFailed")));
        }
        channel.send(page(c));
    }

    /** Gives the account its starting deck: the deck's cards join the collection and the deck joins the collection's decks. Once only. */
    private void starter(final BrowserChannel channel, final CollectionStarter command) {
        final Collection c = mine(channel);
        if (c == null) {
            return;
        }
        final Deck deck = StarterDecks.of(command.color());
        if (deck == null) {
            netLog.warn("Unknown starting deck {}", command.color());
            return;
        }
        final List<PaperCard> cards = new ArrayList<>();
        for (final var section : deck) {
            for (final Map.Entry<PaperCard, Integer> e : section.getValue()) {
                for (int i = 0; i < e.getValue(); i++) {
                    cards.add(e.getKey());
                }
            }
        }
        try {
            if (!c.takeStarter(command.color(), cards)) {
                channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionStarterTaken")));
                return;
            }
        } catch (final IOException e) {
            netLog.error(e, "Could not save the starting deck");
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionSaveFailed")));
            return;
        }
        synchronized (DeckCatalog.DECKS) {
            final IStorage<Deck> folder = AccountDecks.collectionFolder(accounts, account.get());
            final Deck saved = new Deck(deck, folder.contains(deck.getName()) ? CollectionDecks.freeName(folder) : deck.getName());
            folder.add(saved);
        }
        channel.send(page(c));
    }

    /**
     * Opens one pack of the stock. The cards are made first, so a kind Forge can no longer make stays in the stock. The pack leaves the
     * stock before its cards join the collection: a failure in between loses a pack rather than giving its cards twice.
     */
    private void openPack(final BrowserChannel channel, final CollectionOpenPack command) {
        final Collection c = mine(channel);
        if (c == null) {
            return;
        }
        final List<PaperCard> got = packCards(command.kind());
        if (got == null || got.isEmpty()) {
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionCannotOpen", packName(command.kind()))));
            return;
        }
        final CardPool before = c.cards();
        try {
            if (!c.takePack(command.kind())) {
                channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionNoSuchPack", packName(command.kind()))));
                return;
            }
            c.add(got);
        } catch (final IOException e) {
            netLog.error(e, "Could not open a pack {}", command.kind());
            channel.send(new ErrorMessage(Localizer.getInstance().getMessage("lblWebCollectionSaveFailed")));
            return;
        }
        channel.send(new PackOpened(packName(command.kind()), opened(got, before), page(c)));
    }

    /** The cards of a new pack of a kind, or null when Forge cannot make that kind. */
    static List<PaperCard> packCards(final String kind) {
        if (!kind.startsWith("booster:")) {
            return null;
        }
        final CardEdition edition = FModel.getMagicDb().getEditions().get(kind.substring("booster:".length()));
        final BoosterPack pack = edition == null ? null : BoosterPack.fromSet(edition);
        return pack == null ? null : pack.getCards();
    }

    /** The pack's cards as the page shows them. A card is fresh at its first copy only, when the account had none before. */
    static List<OpenedCard> opened(final List<PaperCard> got, final CardPool before) {
        final Set<String> seen = new HashSet<>();
        final List<OpenedCard> out = new ArrayList<>();
        for (final PaperCard p : got) {
            final boolean fresh = before.countByName(p.getName()) == 0 && seen.add(p.getName());
            out.add(new OpenedCard(p.getName(), Foil.key(p), p.getEdition(), p.getRarity(), p.isFoil(), fresh));
        }
        return out;
    }

    /** The result's line about the packs a match paid. */
    public static PackReward reward(final Rewards.Prize prize) {
        final List<PackRow> rows = new ArrayList<>();
        prize.packs().forEach((kind, n) -> rows.add(new PackRow(kind, packName(kind), n)));
        return new PackReward(rows, prize.count(), prize.won(), prize.pvp(), prize.tooShort(), prize.freeDeck(), Rewards.MIN_TURNS);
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
