package forge.ai;

import forge.game.Game;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.zone.ZoneType;
import org.testng.annotations.Test;

import java.util.Set;

import static org.testng.Assert.assertEquals;

/** Which plays make auto-pass stop and ask. */
public class AvailableActionsTest extends AITest {

    private static final int PLENTY_MS = 10_000;

    /** Whether auto-pass stops for the second player, checked in both forms the prompt can use. */
    private boolean stops(final PhaseType phase, final boolean ownTurn, final String permanent, final String inHand) {
        final Game game = initAndCreateGame();
        final Player player = game.getPlayers().get(1);
        addCard(permanent, player);
        addCard("Mountain", player);
        if (inHand != null) {
            addCardToZone(inHand, player, ZoneType.Hand);
        }
        addCardToZone("Forest", player, ZoneType.Library);
        game.getPhaseHandler().devModeSet(phase, ownTurn ? player : game.getPlayers().get(0));
        game.getAction().checkStateEffects(true);
        final boolean stops = AvailableActions.compute(player, PLENTY_MS, Set.of());
        assertEquals(AvailableActions.anyWorthStopping(player, AvailableActions.collectActionable(player, PLENTY_MS), Set.of()), stops);
        return stops;
    }

    @Test
    public void aLandThatFindsALandWaitsForTheEndOfTheOpponentsTurn() {
        assertEquals(stops(PhaseType.UPKEEP, false, "Evolving Wilds", null), false);
        assertEquals(stops(PhaseType.MAIN1, false, "Evolving Wilds", null), false);
        assertEquals(stops(PhaseType.END_OF_TURN, false, "Evolving Wilds", null), true);
    }

    @Test
    public void aLandThatFindsALandStopsInThePlayersOwnMainPhases() {
        assertEquals(stops(PhaseType.UPKEEP, true, "Evolving Wilds", null), false);
        assertEquals(stops(PhaseType.MAIN1, true, "Evolving Wilds", null), true);
    }

    @Test
    public void otherPlaysStillStopInTheOpponentsTurn() {
        assertEquals(stops(PhaseType.MAIN1, false, "Evolving Wilds", "Lightning Bolt"), true);
        assertEquals(stops(PhaseType.MAIN1, false, "Commander's Sphere", null), true);
    }
}
