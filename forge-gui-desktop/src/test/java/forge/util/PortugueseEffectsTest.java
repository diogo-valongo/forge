package forge.util;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static org.testng.Assert.assertEquals;

/** What the engine writes about a spell or ability, in Portuguese. */
public class PortugueseEffectsTest {

    @DataProvider
    public Object[][] effects() {
        return new Object[][] {
                {"Ana draws two cards.", "Ana compra dois cards."},
                {"Ana creates two 1/1 blue Bird creature tokens with flying.", "Ana cria duas fichas de criatura 1/1 azuis do tipo Ave com voar."},
                {"Shock (12) deals 2 damage to Beto.", "Shock (12) causa 2 de dano a Beto."},
                {"Exile another target nonland permanent. Its controller draws two cards.", "Exile outra permanente alvo que não seja terreno. O controlador dela compra dois cards."},
                {"Counter  unless its controller pays {1}.", "Anule o alvo, a menos que seu controlador pague {1}."},
                {"Ana creates a token that's a copy of .", "Ana cria uma ficha que é uma cópia do alvo."},
                {"Ana puts a +1/+1 counter on Urso (32).", "Ana coloca um marcador +1/+1 em Urso (32)."},
                {"Return a land you control to its owner's hand.", "Devolva um terreno que você controla para a mão do dono."},
                {"Until end of turn, target creature gets +2/+2.", "Até o final do turno, a criatura alvo recebe +2/+2."},
                {"Targeting:", "Alvos:"},
                {"Exile the top card of your library face down.", "Exile o card do topo do grimório com a face para baixo."},
                {"{T}: Add {G}.", "{T}: Adicione {G}."},
        };
    }

    @Test(dataProvider = "effects")
    public void aSentenceOfKnownPartsIsTranslated(final String english, final String portuguese) {
        assertEquals(Lang.initInstance("pt-BR").translateEffect(english), portuguese);
    }

    @Test
    public void aSentenceWithAnUnknownPartStaysAsItIs() {
        for (final String text : new String[] {"Ana puts a name sticker on Urso (32).", "Ana sings to target creature.", "Destroy CARDNAME when it blinks."}) {
            assertEquals(Lang.initInstance("pt-BR").translateEffect(text), text);
        }
    }

    @Test
    public void aTokenIsNamedByWhatItIs() {
        assertEquals(Lang.initInstance("pt-BR").getTokenName("Bird", null, "Token"), "Ficha de Ave");
        assertEquals(Lang.initInstance("pt-BR").getTokenName("Eldrazi Spawn", null, "Token"), "Ficha de Prole Eldrazi");
    }

    @Test
    public void otherLanguagesKeepTheEnglishText() {
        assertEquals(Lang.initInstance("en-US").translateEffect("Ana draws two cards."), "Ana draws two cards.");
    }
}
