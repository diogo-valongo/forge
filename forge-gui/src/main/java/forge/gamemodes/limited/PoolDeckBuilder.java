package forge.gamemodes.limited;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import forge.card.ColorSet;
import forge.card.MagicColor;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;

/**
 * Builds a first version of a player's deck from a drafted or sealed pool (Forja-Mágica), with the builders the AI uses for
 * its own decks. Unlike those, it also considers the cards that only the AI cannot play well.
 */
public final class PoolDeckBuilder {
    /** The spells a 40-card deck holds. */
    private static final int SPELLS = 22;
    /** What a missing spell costs a colour pair. It is worse than the score of a card without a ranking, which is -100. */
    private static final double MISSING = -150;

    private PoolDeckBuilder() {
    }

    /** A 40-card deck in the two colours that have the pool's best cards. The basic lands come from landSet. */
    public static Deck limited(final List<PaperCard> pool, final String landSet) {
        final List<PaperCard> cards = usable(pool);
        final LimitedDeckBuilder builder = new LimitedDeckBuilder(new ArrayList<>(cards)) {
            @Override
            protected void checkRemRandomDeckCards() {
                // The AI drops cards it needs help to use and fills their place with lands. A person can use them
            }
        };
        includeCardsHiddenFromAi(builder);
        builder.setColors(bestColors(cards));
        return builder.buildDeck(landSet);
    }

    /** A 60-card Commander Draft deck. commanders holds the player's own choice, or is empty to let the builder choose. */
    public static Deck commander(final List<PaperCard> pool, final List<PaperCard> commanders, final String landSet) {
        final CommanderDraftDeckBuilder builder = new CommanderDraftDeckBuilder(usable(pool), new DeckColors(),
                commanders.isEmpty() ? null : commanders.get(0), commanders.size() < 2 ? null : commanders.get(1)) {
            @Override
            protected void checkRemRandomDeckCards() {
                // As in limited
            }
        };
        includeCardsHiddenFromAi(builder);
        return builder.buildDeck(landSet);
    }

    /** The pool without its basic lands, which the builders add as needed, and without cards that do not go in the main deck. */
    private static List<PaperCard> usable(final List<PaperCard> pool) {
        final List<PaperCard> cards = new ArrayList<>(pool);
        cards.removeIf(c -> c.getRules().getType().isBasicLand() || DeckSection.matchingSection(c) != DeckSection.Main);
        return cards;
    }

    private static void includeCardsHiddenFromAi(final LimitedDeckBuilder builder) {
        final List<PaperCard> hidden = builder.availableList.stream()
                .filter(c -> !c.getRules().getAiHints().getRemNonCommanderDecks()).collect(Collectors.toList());
        builder.aiPlayables.addAll(hidden);
        builder.availableList.removeAll(hidden);
    }

    private static ColorSet bestColors(final List<PaperCard> cards) {
        ColorSet best = null;
        double bestScore = 0;
        for (int i = 0; i < MagicColor.WUBRG.length; i++) {
            for (int j = i + 1; j < MagicColor.WUBRG.length; j++) {
                final ColorSet pair = ColorSet.fromMask(MagicColor.WUBRG[i] | MagicColor.WUBRG[j]);
                final double score = score(cards, pair);
                if (best == null || score > bestScore) {
                    best = pair;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    /** The total ranking of the best spells that fit the colours. */
    private static double score(final List<PaperCard> cards, final ColorSet colors) {
        final List<Double> scores = cards.stream()
                .filter(c -> !c.getRules().getType().isLand() && c.getRules().getDeckbuildingColors().hasNoColorsExcept(colors))
                .map(CardRanker::getRawScore).sorted(Comparator.reverseOrder()).limit(SPELLS).collect(Collectors.toList());
        return scores.stream().mapToDouble(Double::doubleValue).sum() + (SPELLS - scores.size()) * MISSING;
    }
}
