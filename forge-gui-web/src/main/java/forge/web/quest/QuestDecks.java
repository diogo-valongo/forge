package forge.web.quest;

import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.gamemodes.quest.QuestController;
import forge.model.FModel;
import forge.util.Localizer;
import forge.web.deck.OwnedPool;

import java.util.Map;

/**
 * The current quest's decks as the web deck editor holds them (Forja-Mágica). The editor edits a quest deck like a draft or sealed
 * pool: its Sideboard section holds the quest's cards that the deck does not use, so cards only move between the quest's cards and
 * the deck. The deck's own sideboard is set aside while it is edited and put back when it is saved.
 */
public final class QuestDecks {
    /** The quest files and FModel's current quest are shared by every session, so one thread reads or changes them at a time. */
    public static final Object LOCK = new Object();

    private QuestDecks() {
    }

    /** The current quest's cards, as a deck editor's pool. quest is the quest's name, so a deck is never saved into another quest. */
    public static OwnedPool pool(final String quest) {
        return new OwnedPool() {
            @Override
            public CardPool cards() {
                synchronized (LOCK) {
                    final CardPool all = new CardPool();
                    all.addAll(FModel.getQuest().getAssets().getCardPool());
                    return all;
                }
            }

            @Override
            public String landSet() {
                return QuestDecks.landSet();
            }

            @Override
            public String store(final Deck real) {
                return QuestDecks.store(quest, real);
            }

            @Override
            public boolean quest() {
                return true;
            }

            @Override
            public String managedKey() {
                return "lblWebQuestDeckManaged";
            }

            @Override
            public String ownCardsKey() {
                return "lblWebQuestDeckOwnCards";
            }
        };
    }

    /** The saved deck as the editor holds it: the same cards, with the quest's unused cards in place of the sideboard. */
    public static Deck view(final Deck saved) {
        synchronized (LOCK) {
            final CardPool owned = new CardPool();
            owned.addAll(FModel.getQuest().getAssets().getCardPool());
            return view(saved, owned);
        }
    }

    /** The saved deck as the editor holds it: the same cards, with the owned cards it does not use in place of the sideboard. */
    public static Deck view(final Deck saved, final CardPool owned) {
        final Deck view = new Deck(saved, saved.getName());
        final CardPool rest = new CardPool();
        rest.addAll(owned);
        // As in desktop's quest editor, a card the deck uses is not offered again, whichever section it is in
        for (final Map.Entry<DeckSection, CardPool> section : saved) {
            rest.removeAll(section.getValue());
        }
        final CardPool side = view.getOrCreate(DeckSection.Sideboard);
        side.clear();
        side.addAll(rest);
        return view;
    }

    /** The deck to save or to judge: the editor's deck without the quest's unused cards, and with its own sideboard back. */
    public static Deck real(final Deck view, final CardPool side) {
        final Deck real = new Deck(view, view.getName());
        final CardPool own = real.getOrCreate(DeckSection.Sideboard);
        own.clear();
        if (side != null) {
            own.addAll(side);
        }
        return real;
    }

    /** Saves a deck into the quest it was opened from. Returns why it could not, or null. */
    static String store(final String quest, final Deck real) {
        synchronized (LOCK) {
            final QuestController current = FModel.getQuest();
            if (current.getAssets() == null || !quest.equals(current.getName()) || !current.getMyDecks().contains(real.getName())) {
                return Localizer.getInstance().getMessage("lblWebQuestDeckGone", real.getName());
            }
            current.getMyDecks().add(real);
            current.save();
            return null;
        }
    }

    /** The code of the edition new basic lands come from in the current quest, as desktop's quest editor picks it. */
    public static String landSet() {
        synchronized (LOCK) {
            return FModel.getQuest().getDefaultLandSet().getCode();
        }
    }

    /** How many cards the deck plays with: every section but the sideboard. */
    static int size(final Deck deck) {
        int cards = 0;
        for (final Map.Entry<DeckSection, CardPool> section : deck) {
            if (section.getKey() != DeckSection.Sideboard) {
                cards += section.getValue().countAll();
            }
        }
        return cards;
    }
}
