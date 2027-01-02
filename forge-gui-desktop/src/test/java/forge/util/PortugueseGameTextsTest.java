package forge.util;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.List;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNull;

/** Costs, type lines, notes, questions and rules of the card scripts in Portuguese. These read the texts in res/languages. */
public class PortugueseGameTextsTest {
    private Lang lang;

    @BeforeClass
    public void readTexts() {
        TextTranslation.load("pt-BR", "../forge-gui/res/languages/");
        lang = Lang.initInstance("pt-BR");
    }

    @AfterClass
    public void forgetTexts() {
        TextTranslation.load("en-US", "../forge-gui/res/languages/");
        Lang.initInstance("en-US");
    }

    @DataProvider
    public Object[][] costs() {
        return new Object[][] {
                {"Sacrifice a creature with power 1 or greater", "Sacrifique uma criatura com poder 1 ou mais"},
                {"Tap two untapped creatures", "Vire duas criaturas desviradas"},
                {"Tap five untapped Merfolks you control", "Vire cinco Tritões desvirados que você controla"},
                {"Remove two charge counters from CARDNAME", "Remova dois marcadores de carga de CARDNAME"},
                {"Exile a Card.Blue+Other card from your hand", "Exile outro card azul da sua mão"},
                {"Discard a card at random", "Descarte um card ao acaso"},
                {"{2}, Pay 3 life", "{2}, pague 3 pontos de vida"},
                {"Sacrifice this artifact", "Sacrifique este artefato"},
        };
    }

    @Test(dataProvider = "costs")
    public void aCostIsTranslated(final String english, final String portuguese) {
        assertEquals(lang.translateCostDescription(english), portuguese);
    }

    @DataProvider
    public Object[][] types() {
        return new Object[][] {
                {"Legendary Creature - Elf Warrior", "Criatura Lendária — Elfo Guerreiro"},
                {"Basic Land - Forest", "Terreno Básico — Floresta"},
                {"Artifact - Equipment", "Artefato — Equipamento"},
                {"Instant", "Mágica Instantânea"},
        };
    }

    @Test(dataProvider = "types")
    public void aTypeLineIsTranslated(final String english, final String portuguese) {
        assertEquals(lang.translateType(english), portuguese);
    }

    @DataProvider
    public Object[][] notes() {
        return new Object[][] {
                {"Token", "Ficha"},
                {"Charge counters: 2", "Marcadores de carga: 2"},
                {"(chosen type: Goblin, Elf)", "(tipos escolhidos: Goblin, Elfo)"},
                {"=Attached: Espada (3)=", "=Anexados: Espada (3)="},
                {"*Attached to Urso (5)*", "*Anexado a Urso (5)*"},
                {"Current Card Colors: White, Blue", "Cores atuais: branco, azul"},
                {"Voar", "Voar"},
        };
    }

    @Test(dataProvider = "notes")
    public void aNoteUnderTheRulesIsTranslated(final String english, final String portuguese) {
        assertEquals(lang.translateNote(english), portuguese);
    }

    @DataProvider
    public Object[][] questions() {
        return new Object[][] {
                {"Name a card for Urso", "Escolha o nome de um card para Urso"},
                {"Urso (5) can't block alone.", "Urso (5) não pode bloquear sozinho."},
                {"Waiting for opponent...", "Esperando o oponente..."},
                {"Turn 3 (Ana)", "Turno 3 (Ana)"},
        };
    }

    @Test(dataProvider = "questions")
    public void aQuestionWrittenInTheCodeIsTranslated(final String english, final String portuguese) {
        assertEquals(lang.translateTargetPrompt(english), portuguese);
    }

    @Test
    public void aCounterIsNamedAlone() {
        assertEquals(lang.translateCounter("Charge"), "Carga");
        assertEquals(lang.translateCounter("+1/+1"), "+1/+1");
    }

    @Test
    public void rulesAreWordedFromTheDictionaryWithTheCardsName() {
        final String rules = lang.translateRules("When Gray Ogre enters, draw a card.", List.of("Gray Ogre"), "Ogro Cinzento");
        assertEquals(rules, "Quando Ogro Cinzento entrar no campo de batalha, compre um card.");
        assertNull(lang.translateRules("Gray Ogre sings a song nobody knows.", List.of("Gray Ogre"), "Ogro Cinzento"));
    }

    @Test
    public void otherLanguagesKeepTheEnglish() {
        final Lang english = new forge.util.lang.LangEnglish();
        assertEquals(english.translateCostDescription("Sacrifice a creature"), "Sacrifice a creature");
        assertEquals(english.translateNote("Token"), "Token");
        assertEquals(english.translateType("Instant"), "Instant");
        assertEquals(english.translateCounter("Charge"), "Charge");
        assertEquals(english.translateKeyword("Flying"), "Flying");
    }
}
