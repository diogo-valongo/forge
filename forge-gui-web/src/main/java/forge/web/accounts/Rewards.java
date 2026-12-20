package forge.web.accounts;

import forge.card.CardEdition;
import forge.game.GameView;
import forge.game.player.PlayerView;
import forge.deck.CardPool;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;
import forge.model.FModel;
import forge.util.IHasForgeLog;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Packs won by playing (Forja-Mágica). A match against the AI pays 2 packs for a win and 1 for a loss; a match against a friend pays
 * 3 and 2, but only to a seat whose deck is made of the account's own cards (ownedOnly). A match that ends before its games add up to MIN_TURNS turns pays nothing, so conceding at once does not farm packs.
 * Each pack is a booster of a random edition among the core sets and expansions that Forge can make boosters for.
 */
public final class Rewards implements IHasForgeLog {
    /** forge.web.rewardMinTurns changes it, for trying the rewards out locally. */
    public static final int MIN_TURNS = Integer.getInteger("forge.web.rewardMinTurns", 6);

    /** What a match paid: the packs by kind, and whether it was against a friend. tooShort is true when it paid nothing for its length. */
    public record Prize(Map<String, Integer> packs, boolean pvp, boolean won, boolean tooShort, boolean freeDeck) {
        public int count() {
            return packs.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    public static int packsFor(final boolean won, final boolean pvp) {
        return pvp ? (won ? 3 : 2) : (won ? 2 : 1);
    }

    /** The editions a reward pack can come from: released core sets and expansions with a booster. */
    static List<CardEdition> editions() {
        final Date now = new Date();
        final List<CardEdition> out = new ArrayList<>();
        for (final CardEdition e : FModel.getMagicDb().getEditions()) {
            if ((e.getType() == CardEdition.Type.CORE || e.getType() == CardEdition.Type.EXPANSION) && !PackKinds.rewardTypes(e).isEmpty()
                    && e.getDate() != null && !e.getDate().after(now)) {
                out.add(e);
            }
        }
        return out;
    }

    /**
     * Whether a deck is made of the account's own cards: no card in more copies than the collection has, counting all of the deck's
     * sections, as MTG Arena counts them. Basic lands are free. A free deck, which may use any card, pays no packs.
     */
    public static boolean ownedOnly(final Deck deck, final Collection collection) {
        if (deck == null) {
            return false;
        }
        final CardPool owned = collection.cards();
        final Map<String, Integer> used = new HashMap<>();
        for (final Map.Entry<DeckSection, CardPool> section : deck) {
            for (final Map.Entry<PaperCard, Integer> e : section.getValue()) {
                if (!e.getKey().getRules().getType().isBasicLand()) {
                    used.merge(e.getKey().getName(), e.getValue(), Integer::sum);
                }
            }
        }
        for (final Map.Entry<String, Integer> e : used.entrySet()) {
            if (owned.countByName(e.getKey()) < e.getValue()) {
                return false;
            }
        }
        return true;
    }

    /** Adds the packs a finished match pays to a collection, and says what they were. */
    public static Prize award(final Collection collection, final boolean won, final boolean pvp, final int turns, final Random random)
            throws IOException {
        if (turns < MIN_TURNS) {
            return new Prize(Map.of(), pvp, won, true, false);
        }
        final List<CardEdition> from = editions();
        final Map<String, Integer> got = new LinkedHashMap<>();
        if (from.isEmpty()) {
            return new Prize(got, pvp, won, false, false);
        }
        for (int i = packsFor(won, pvp); i > 0; i--) {
            final CardEdition edition = from.get(random.nextInt(from.size()));
            final List<String> types = PackKinds.rewardTypes(edition);
            got.merge(PackKinds.id(edition, types.get(random.nextInt(types.size()))), 1, Integer::sum);
        }
        for (final Map.Entry<String, Integer> e : got.entrySet()) {
            collection.addPacks(e.getKey(), e.getValue());
        }
        return new Prize(got, pvp, won, false, false);
    }

    /**
     * Follows one seat's match (Forja-Mágica): it adds up the turns of each game as the game ends and, when the match is over, pays its
     * packs. A game is counted once, even when a reloading browser makes the seat see the end again.
     */
    public static final class MatchWatch {
        private final Set<Integer> counted = new HashSet<>();
        /** False when the seat plays a free deck, which pays nothing. */
        private final boolean owned;
        private int turns;
        private boolean paid;

        public MatchWatch(final boolean owned) {
            this.owned = owned;
        }

        /** Called when a game of the match ends. Returns the prize once the match is over, or null. */
        public synchronized Prize gameOver(final GameView gv, final Set<PlayerView> mine, final Collection collection) {
            if (gv == null || paid || mine.isEmpty()) {
                return null;
            }
            if (counted.add(gv.getId())) {
                turns += gv.getTurn();
            }
            if (!gv.isMatchOver()) {
                return null;
            }
            paid = true;
            final String winner = gv.getWinningPlayerName();
            boolean won = false;
            for (final PlayerView p : mine) {
                won |= winner != null && winner.equals(p.getLobbyPlayerName());
            }
            final Set<Integer> me = new HashSet<>();
            mine.forEach(p -> me.add(p.getId()));
            boolean pvp = false;
            for (final PlayerView p : gv.getPlayers()) {
                pvp |= !me.contains(p.getId()) && !p.isAI();
            }
            if (!owned) {
                return new Prize(Map.of(), pvp, won, false, true);
            }
            try {
                return award(collection, won, pvp, turns, ThreadLocalRandom.current());
            } catch (final IOException e) {
                netLog.error(e, "Could not save the packs a match paid");
                return null;
            }
        }
    }
}
