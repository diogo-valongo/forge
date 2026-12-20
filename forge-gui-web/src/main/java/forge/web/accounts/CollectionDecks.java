package forge.web.accounts;

import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckProxy;
import forge.model.FModel;
import forge.util.Localizer;
import forge.util.storage.IStorage;
import forge.web.deck.DeckCatalog;
import forge.web.deck.OwnedPool;

/**
 * The decks of an account's collection (Forja-Mágica). They are the account's Constructed decks in the folder named {@link #FOLDER},
 * so the table's deck lists show them like any other deck. The editor opens a deck in that folder as a pool of the owned cards, so it
 * only ever holds cards the account has. Decks outside the folder are free decks, which may use any card.
 */
public final class CollectionDecks {
    /** The folder's name. It is fixed, not translated, so the decks stay in the same folder whatever the language. */
    public static final String FOLDER = "Coleção";

    private CollectionDecks() {
    }

    /** Whether a deck's folder path, as DeckCatalog.pathOf gives it, is the collection's folder or inside it. */
    public static boolean inFolder(final String path) {
        return path != null && (path.equals("/" + FOLDER) || path.startsWith("/" + FOLDER + "/"));
    }

    /** The collection's folder of the decks in use. AccountDecks makes it before an account's decks are loaded. */
    public static IStorage<Deck> folder() {
        final IStorage<Deck> found = FModel.getDecks().getConstructed().tryGetFolder(FOLDER);
        return found != null ? found : FModel.getDecks().getConstructed().getFolderOrCreate(FOLDER);
    }

    /** The collection's cards as a deck editor's pool, which saves into the folder at this path. */
    public static OwnedPool pool(final Collection collection, final IStorage<Deck> folder) {
        return new OwnedPool() {
            @Override
            public CardPool cards() {
                return collection.cards();
            }

            @Override
            public String landSet() {
                return DeckProxy.getDefaultLandSet(new Deck()).getCode();
            }

            @Override
            public String store(final Deck real) {
                synchronized (DeckCatalog.DECKS) {
                    folder.add(real);
                }
                return null;
            }

            @Override
            public String managedKey() {
                return "lblWebCollectionDeckManaged";
            }

            @Override
            public String ownCardsKey() {
                return "lblWebCollectionDeckOwnCards";
            }
        };
    }

    /** A new deck's name in the folder that no deck there has yet. */
    public static String freeName(final IStorage<Deck> folder) {
        final String base = Localizer.getInstance().getMessage("lblWebCollectionNewDeck");
        String name = base;
        for (int i = 2; folder.contains(name); i++) {
            name = base + " " + i;
        }
        return name;
    }
}
