package forge.ai;

import forge.card.mana.ManaCost;
import forge.game.Game;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.zone.ZoneType;
import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;

/** The cost shown on a card in hand is the one the player would be asked to pay. */
public class CastCostsTest extends AITest {

    private Player player;

    private void board(final String... names) {
        final Game game = initAndCreateGame();
        player = game.getPlayers().get(1);
        for (final String name : names) {
            addCard(name, player);
        }
        game.getPhaseHandler().devModeSet(PhaseType.MAIN1, player);
        game.getAction().checkStateEffects(true);
    }

    private ManaCost shownInHand(final String name) {
        final Card card = addCardToZone(name, player, ZoneType.Hand);
        CastCosts.updateViews(player);
        return card.getView().getCastCost();
    }

    @Test
    public void affinityCountsTheBoard() {
        board("Ornithopter", "Memnite");
        assertEquals(shownInHand("Frogmite").getSimpleString(), "{2}");
    }

    @Test
    public void aCostReducedToNothingIsZero() {
        board("Ornithopter", "Memnite", "Ornithopter", "Memnite", "Ornithopter");
        assertEquals(shownInHand("Frogmite").getSimpleString(), "{0}");
    }

    @Test
    public void anotherPermanentReducesOrRaisesTheCost() {
        board("Goblin Electromancer");
        assertEquals(shownInHand("Divination").getSimpleString(), "{1}{U}");
        board("Thalia, Guardian of Thraben");
        assertEquals(shownInHand("Lightning Bolt").getSimpleString(), "{1}{R}");
    }

    @Test
    public void aConditionThatIsNotMetChangesNothing() {
        board();
        assertEquals(shownInHand("Ghalta, Primal Hunger").getSimpleString(), "{10}{G}{G}");
        board("Colossal Dreadmaw");
        assertEquals(shownInHand("Ghalta, Primal Hunger").getSimpleString(), "{4}{G}{G}");
    }

    @Test
    public void delveIsThePlayersChoiceSoItIsNotCounted() {
        board();
        for (int i = 0; i < 5; i++) {
            addCardToZone("Island", player, ZoneType.Graveyard);
        }
        assertEquals(shownInHand("Treasure Cruise").getSimpleString(), "{7}{U}");
    }

    @Test
    public void landsHaveNoCostAndXStays() {
        board();
        assertEquals(shownInHand("Island"), ManaCost.NO_COST);
        assertEquals(shownInHand("Fireball").getSimpleString(), "{X}{R}");
    }
}
