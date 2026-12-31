package forge.web.rogue;

import forge.gamemodes.rogue.AetherUpgrade;
import forge.gamemodes.rogue.RogueConfig;
import forge.gamemodes.rogue.RogueDeck;
import forge.gamemodes.rogue.RogueEvent;
import forge.gamemodes.rogue.RogueTutorial;
import forge.gamemodes.rogue.effect.AetherEffect;
import forge.gamemodes.rogue.effect.ChestEffect;
import forge.gamemodes.rogue.effect.CursedEffect;
import forge.gamemodes.rogue.effect.DescensionLevel;
import forge.gamemodes.rogue.effect.EventEffect;
import forge.gamemodes.rogue.effect.NPCEffect;
import forge.gamemodes.rogue.effect.RogueEffect;
import forge.gamemodes.rogue.effect.WoundEffect;
import forge.gamemodes.rogue.effect.WrathfulEffect;
import forge.localinstance.properties.ForgeConstants;
import forge.util.CardTranslation;
import forge.util.TextTranslation;
import forge.web.WebTestSupport;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Rogue Commander's stories and effects are English in the code. texts-pt-BR.txt must keep up when they change. */
public class RogueTextsTest {
    /** Words that give away a sentence left in English. */
    private static final Pattern ENGLISH = Pattern.compile("(?i)\\b(the|your|you|with|and|gain|each|this|from|when|whenever|are)\\b");

    @BeforeClass
    public void portuguese() {
        WebTestSupport.initModel();
        CardTranslation.preloadTranslation("pt-BR", ForgeConstants.LANG_DIR);
    }

    @AfterClass(alwaysRun = true)
    public void english() {
        CardTranslation.preloadTranslation("en-US", ForgeConstants.LANG_DIR);
    }

    private static void check(final List<String> missing, final String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        final String shown = WebRogue.translated(text);
        // Card names stay in English
        if (ENGLISH.matcher(shown.replace("The One Ring", "")).find()) {
            missing.add(shown);
        }
    }

    @Test
    public void everyTextIsTranslated() {
        final List<String> missing = new ArrayList<>();
        for (final RogueEvent event : RogueEvent.values()) {
            check(missing, event.getDisplayName());
            check(missing, event.getRawDescription());
            for (final RogueEvent.EventChoice choice : event.getChoices()) {
                check(missing, choice.label());
                check(missing, choice.resultText());
            }
        }
        for (final RogueTutorial tutorial : RogueTutorial.values()) {
            if (WebRogue.told(tutorial)) {
                check(missing, tutorial.getTitle());
                tutorial.getMessageChunks().forEach(chunk -> check(missing, chunk));
            }
        }
        final List<RogueEffect> effects = new ArrayList<>();
        effects.addAll(List.of(EventEffect.values()));
        effects.addAll(List.of(NPCEffect.values()));
        effects.addAll(List.of(ChestEffect.values()));
        effects.addAll(List.of(WoundEffect.values()));
        effects.addAll(List.of(CursedEffect.values()));
        effects.addAll(List.of(WrathfulEffect.values()));
        effects.addAll(List.of(DescensionLevel.values()));
        for (final RogueEffect effect : effects) {
            check(missing, effect.getDisplayName());
            check(missing, effect.getRawDescription());
        }
        for (final AetherEffect work : AetherEffect.values()) {
            check(missing, work.getDisplayName());
            for (int rank = 0; rank <= work.getMaxRank(); rank++) {
                check(missing, work.getDescriptionWithAllRanks(rank, AetherUpgrade.getMaxLevel()));
            }
        }
        for (final AetherUpgrade upgrade : AetherUpgrade.values()) {
            check(missing, upgrade.name);
            check(missing, upgrade.description);
        }
        for (final RogueDeck deck : RogueConfig.loadRogueDecks()) {
            check(missing, deck.getDescription());
            check(missing, deck.getThemeDescription());
            check(missing, deck.getUnlockDescription());
        }
        Assert.assertTrue(missing.isEmpty(), missing.size() + " texts are still English:\n" + String.join("\n", missing));
    }

    @Test
    public void joinedAndFilledTextsAreTranslated() {
        Assert.assertEquals(TextTranslation.translate("should have at least 60 cards"), "deve ter pelo menos 60 cards");
        Assert.assertEquals(TextTranslation.translate("must not contain more than 4 copies of the card Sol Ring"),
                "não pode ter mais de 4 cópias do card Sol Ring");
        Assert.assertEquals(TextTranslation.translate("Dogs are said to be man's best friend. Definitely not this one.\n\nCurrent stats: 1/1 {R}\nUpgraded stats: 1/1 {R} Haste"),
                "Dizem que o cão é o melhor amigo do homem. Este aqui com certeza não é.\n\nAtributos atuais: 1/1 {R}\nAtributos depois da melhoria: 1/1 {R} Ímpeto");
        Assert.assertEquals(TextTranslation.translate("Something nobody translated. Blood Oath"), "Something nobody translated. Juramento de Sangue");
    }

    @Test
    public void englishStaysEnglish() {
        CardTranslation.preloadTranslation("en-US", ForgeConstants.LANG_DIR);
        try {
            Assert.assertEquals(TextTranslation.translate("Blood Oath"), "Blood Oath");
        } finally {
            CardTranslation.preloadTranslation("pt-BR", ForgeConstants.LANG_DIR);
        }
    }
}
