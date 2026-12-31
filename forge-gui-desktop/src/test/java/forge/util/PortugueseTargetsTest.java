package forge.util;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;

/** The target prompts of the card scripts in Portuguese. */
public class PortugueseTargetsTest {

    @DataProvider
    public Object[][] prompts() {
        return new Object[][] {
                {"Select target creature you control", "Escolha uma criatura alvo que você controla"},
                {"Select target creature an opponent controls.", "Escolha uma criatura alvo que um oponente controla"},
                {"Select target nonland permanent", "Escolha uma permanente alvo que não seja terreno"},
                {"Choose target creature card in your graveyard", "Escolha um card de criatura alvo no seu cemitério"},
                {"Select target attacking or blocking creature", "Escolha uma criatura atacante ou bloqueadora alvo"},
                {"Select another target creature you control", "Escolha outra criatura alvo que você controla"},
                {"Select up to two target creatures", "Escolha até duas criaturas alvo"},
                {"Select up to one other target creature", "Escolha até uma outra criatura alvo"},
                {"Select target artifact, creature, or land", "Escolha um artefato, criatura ou terreno alvo"},
                {"Select target instant or sorcery card in your graveyard", "Escolha um card de mágica instantânea ou feitiço alvo no seu cemitério"},
                {"Select target creature with power 4 or greater", "Escolha uma criatura alvo com poder 4 ou mais"},
                {"Select target artifact creature", "Escolha uma criatura artefato alvo"},
                {"Select any target to distribute damage to", "Escolha qualquer alvo para distribuir o dano"},
                {"Select a player", "Escolha um jogador"},
                {"Select target creatures", "Escolha criaturas alvo"},
                {"Select target creature that was dealt damage this turn", "Escolha uma criatura alvo que sofreu dano neste turno"},
                {"Select target artifact or creature card", "Escolha um card de artefato ou criatura alvo"},
                {"Select target noncreature, nonland permanent", "Escolha uma permanente alvo que não seja criatura nem terreno"},
                {"Choose target Vampire or Wizard creature card in your graveyard", "Escolha um card de criatura Vampiro ou Mago alvo no seu cemitério"},
                {"Select any number of target creatures", "Escolha qualquer número de criaturas alvo"},
                {"You may choose a creature card milled this way", "Você pode escolher um card de criatura triturado desta forma"},
                {"Select target creature an opponent controls with power less than Shivan Dragon's power", "Escolha uma criatura alvo que um oponente controla com poder menor que o de Shivan Dragon"},
        };
    }

    @Test(dataProvider = "prompts")
    public void aPromptOfKnownPartsIsTranslated(final String english, final String portuguese) {
        assertEquals(Lang.initInstance("pt-BR").translateTargetPrompt(english), portuguese);
    }

    @Test
    public void aPromptWithAnUnknownPartStaysAsItIs() {
        for (final String prompt : new String[] {"Select target creature that sings", "Select target legendary or Rat card",
                "Choose a card name", "Select target"}) {
            assertEquals(Lang.initInstance("pt-BR").translateTargetPrompt(prompt), prompt);
        }
    }

    @Test
    public void otherLanguagesKeepTheScriptsText() {
        assertEquals(Lang.initInstance("en-US").translateTargetPrompt("Select target creature"), "Select target creature");
    }
}
