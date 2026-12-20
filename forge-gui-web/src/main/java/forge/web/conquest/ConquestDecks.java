package forge.web.conquest;

import forge.card.CardEdition;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.gamemodes.planarconquest.ConquestCommander;
import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestUtil;
import forge.model.FModel;
import forge.util.Localizer;

import java.util.List;
import java.util.Map;

/**
 * A commander's deck of the current conquest as the web deck editor holds it (Forja-Mágica). The editor edits it like a draft or
 * sealed pool: its Sideboard section holds the conquest's available cards that the deck does not use, so cards only move between
 * the conquest's cards and the deck. A conquest deck has no sideboard of its own, and its commander is fixed.
 */
public final class ConquestDecks {
    private ConquestDecks() {
    }

    /** The saved deck as the editor holds it: the same cards, with the conquest's other available cards in place of the sideboard. */
    public static Deck view(final Deck saved) {
        synchronized (WebConquest.LOCK) {
            final Deck view = new Deck(saved, saved.getName());
            // As in the mobile editor, the cards are the ones unlocked and not exiled, one copy of each
            final CardPool rest = ConquestUtil.getAvailablePool();
            for (final Map.Entry<DeckSection, CardPool> section : saved) {
                rest.removeAll(section.getValue());
            }
            final CardPool side = view.getOrCreate(DeckSection.Sideboard);
            side.clear();
            side.addAll(rest);
            return view;
        }
    }

    /** The deck to save or to judge: the editor's deck without the conquest's unused cards. */
    public static Deck real(final Deck view) {
        final Deck real = new Deck(view, view.getName());
        real.getOrCreate(DeckSection.Sideboard).clear();
        return real;
    }

    /** The commander with this card name in the current conquest, when the conquest is the one named. */
    static ConquestCommander commander(final String conquest, final String name) {
        final ConquestData model = FModel.getConquest().getModel();
        if (model == null || !model.getName().equals(conquest)) {
            return null;
        }
        for (final ConquestCommander commander : model.getCommanders()) {
            if (commander.getCard().getName().equals(name)) {
                return commander;
            }
        }
        return null;
    }

    /** Saves the editor's deck as its commander's deck in the conquest it was opened from. Returns why it could not, or null. */
    public static String store(final String conquest, final String commanderName, final Deck view) {
        synchronized (WebConquest.LOCK) {
            final ConquestCommander commander = commander(conquest, commanderName);
            if (commander == null) {
                return Localizer.getInstance().getMessage("lblWebConquestDeckGone", commanderName);
            }
            FModel.getConquest().getDecks().add(real(view));
            // The commander holds the deck it last read
            commander.reloadDeck();
            return null;
        }
    }

    /** The code of the edition new basic lands come from, as the mobile editor picks it: the current plane's sets first. */
    public static String landSet(final Deck deck) {
        synchronized (WebConquest.LOCK) {
            final List<CardEdition> sets = FModel.getConquest().getModel() == null ? List.of() : ConquestUtil.getBasicLandSets(deck);
            return sets.isEmpty() ? null : sets.get(0).getCode();
        }
    }
}
