package forge.web.deck;

import forge.deck.CardPool;
import forge.deck.Deck;

/**
 * Where a deck's cards come from when the player may only use cards they own (Forja-Mágica): a quest's cards, or a web account's
 * collection. The editor edits such a deck like a pool, with the owned cards the deck does not use in its Sideboard section.
 */
public interface OwnedPool {
    /** The cards the deck may use, counting the ones it already uses. */
    CardPool cards();

    /** The code of the edition new basic lands come from. */
    String landSet();

    /** Saves the deck, without the unused owned cards, with its own sideboard. Returns why it could not, or null. */
    String store(Deck real);

    /** Whether this is a quest's cards, whose shop waits while one of its decks is open. */
    default boolean quest() {
        return false;
    }

    /** The language key of the reply to a change that only the owner's own page allows. */
    String managedKey();

    /** The language key of the reply to adding a card the owner does not have. */
    String ownCardsKey();
}
