package forge.ai;

import java.util.List;

import org.testng.AssertJUnit;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import forge.ai.simulation.FlatMonteCarloPicker;
import forge.game.Game;
import forge.game.card.Card;
import forge.game.combat.Combat;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

/** Removal is not a combat trick for the AI's own creature: it exiled its unblocked attacker with Path to Exile for a land. */
public class FlatMonteCarloOwnRemovalTest extends AITest {
    private Game game;
    private Player ai;
    private Player opp;

    /** The AI's attacker, blocked by the given creature (or not blocked), and the AI has priority. */
    private Card attack(final String attackerName, final String blockerName) {
        game = initAndCreateGame();
        game.AI_FLAT_MONTE_CARLO = true;
        game.AI_FLAT_MONTE_CARLO_MAX = true;
        game.AI_TIMEOUT = 20;
        ai = game.getPlayers().get(1);
        opp = game.getPlayers().get(0);
        ai.setTeam(0);
        opp.setTeam(1);
        for (int i = 0; i < 10; i++) {
            addCardToZone("Plains", opp, ZoneType.Library);
        }
        for (final String s : new String[] { "Plains", "Forest", "Island", "Rafiq of the Many", "Rhox Bodyguard",
                "Sublime Archangel", "Battlegrace Angel", "Plains", "Forest", "Island" }) {
            addCardToZone(s, ai, ZoneType.Library);
        }
        addCard("Plains", ai);
        addCard("Forest", ai);
        final Card attacker = addCard(attackerName, ai);
        attacker.setSickness(false);
        game.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_BLOCKERS, ai, false);
        final Combat combat = new Combat(ai);
        combat.addAttacker(attacker, opp);
        if (blockerName != null) {
            combat.addBlocker(attacker, addCard(blockerName, opp));
        }
        combat.setBlocked(attacker, blockerName != null);
        game.getPhaseHandler().setCombat(combat);
        game.getAction().checkStateEffects(true);
        return attacker;
    }

    private Object target(final String spell) {
        final SpellAbility sa = addCardToZone(spell, ai, ZoneType.Hand).getFirstSpellAbility();
        sa.setActivatingPlayer(ai);
        return FlatMonteCarloPicker.combatTarget(ai, sa);
    }

    @Test
    public void keepsPathToExileInsteadOfExilingItsOwnAttacker() {
        final Card squire = attack("Akrasan Squire", null);
        squire.addPTBoost(1, 1, game.getNextTimestamp(), 0); // its own exalted
        addCardToZone("Path to Exile", ai, ZoneType.Hand);
        final List<SpellAbility> plays = ((PlayerControllerAi) ai.getController()).getAi().chooseSpellAbilityToPlay();
        AssertJUnit.assertTrue("should keep the spell, played " + plays,
                plays == null || plays.isEmpty() || plays.get(0) == null);
    }

    @DataProvider(name = "removal")
    public Object[][] removal() {
        return new Object[][] { { "Path to Exile" }, { "Swords to Plowshares" }, { "Murder" }, { "Lightning Bolt" },
                { "Last Gasp" }, { "Unsummon" } };
    }

    @Test(dataProvider = "removal")
    public void removalIsNotATrickForItsOwnAttacker(final String spell) {
        attack("Grizzly Bears", null);
        AssertJUnit.assertNull(target(spell));
    }

    @Test
    public void helpfulTricksStillAimAtItsOwnCreature() {
        Card bears = attack("Grizzly Bears", null);
        AssertJUnit.assertEquals(bears, target("Giant Growth"));
        bears = attack("Grizzly Bears", "Serra Angel");
        AssertJUnit.assertEquals("a blink", bears, target("Cloudshift"));
        AssertJUnit.assertEquals("a bounce that saves it", bears, target("Unsummon"));
        AssertJUnit.assertNull("not exiled just because it dies", target("Path to Exile"));
    }
}
