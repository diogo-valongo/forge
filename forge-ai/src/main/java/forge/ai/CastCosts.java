package forge.ai;

import forge.card.mana.ManaCost;
import forge.card.mana.ManaCostShard;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.cost.Cost;
import forge.game.cost.CostAdjustment;
import forge.game.mana.ManaCostBeingPaid;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.Zone;
import forge.game.zone.ZoneType;
import forge.util.collect.FCollectionView;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * What the cards a player holds would cost to cast right now, with every raise and reduction already in force, so a
 * page can show it before the player starts to pay. Help the player chooses while casting (delve, convoke, assist, a
 * sacrifice) is left out, and so is a reduction that depends on the target.
 */
public final class CastCosts {
    private CastCosts() {}

    /**
     * Puts the current cost on the view of each card in the player's hand and command zone. Runs on the game thread.
     *
     * @return whether any cost changed
     */
    public static boolean updateViews(final Player player) {
        final AtomicBoolean changed = new AtomicBoolean();
        player.runWithController(() -> {
            for (final ZoneType zone : new ZoneType[] { ZoneType.Hand, ZoneType.Command }) {
                for (final Card card : player.getCardsIn(zone)) {
                    final ManaCost now = of(card, player);
                    // ManaCost has no equals, so setting the same cost again would count as a change
                    if (!sameCost(now, card.getView().getCastCost())) {
                        card.getView().updateCastCost(now);
                        changed.set(true);
                    }
                }
            }
        }, new NoExtraHelp(player));
        return changed.get();
    }

    private static boolean sameCost(final ManaCost now, final ManaCost shown) {
        return (now == null ? ManaCost.NO_COST : now).getSimpleString().equals(shown.getSimpleString());
    }

    /** The mana to cast this card's own spell now, or null for a land and for a split card, which has two costs. */
    static ManaCost of(final Card card, final Player player) {
        final SpellAbility own = card.isSplitCard() ? null : card.getFirstSpellAbility();
        if (own == null || !own.isSpell() || own.getPayCosts() == null || card.getManaCost().isNoCost()) {
            return null;
        }
        final SpellAbility spell = own.copy(player);
        // The commander tax and some statics look at where the card is cast from
        final Zone castFrom = card.getCastFrom();
        card.setCastFrom(card.getZone());
        try {
            final Cost cost = CostAdjustment.adjust(spell.getPayCosts(), spell, false);
            if (cost.getCostMana() == null) {
                return ManaCost.ZERO;
            }
            final ManaCostBeingPaid mana = new ManaCostBeingPaid(cost.getCostMana().getManaCostFor(spell));
            CostAdjustment.adjust(mana, spell, player, new CardCollection(), true, false);
            final ManaCost now = mana.toManaCost();
            // A cost reduced to nothing is still a cost
            return now.isNoCost() ? ManaCost.ZERO : now;
        } finally {
            card.setCastFrom(castFrom);
        }
    }

    /** Answers the cost questions without a prompt, and declines whatever the player may choose to add. */
    private static final class NoExtraHelp extends PlayerControllerAi {
        private NoExtraHelp(final Player player) {
            super(player.getGame(), player, player.getOriginalLobbyPlayer());
        }

        @Override
        public Player choosePlayerToAssistPayment(final FCollectionView<Player> options, final SpellAbility sa, final String title, final int max) {
            return null;
        }

        @Override
        public CardCollectionView chooseCardsToDelve(final int genericAmount, final CardCollection grave) {
            return CardCollection.EMPTY;
        }

        @Override
        public Map<Card, ManaCostShard> chooseCardsForConvokeOrImprovise(final SpellAbility sa, final ManaCost manaCost,
                final CardCollectionView untappedCards, final boolean artifacts, final boolean creatures, final Integer maxReduction) {
            return Map.of();
        }

        @Override
        public CardCollectionView choosePermanentsToSacrifice(final SpellAbility sa, final int min, final int max,
                final CardCollectionView validTargets, final String message) {
            return CardCollection.EMPTY;
        }
    }
}
