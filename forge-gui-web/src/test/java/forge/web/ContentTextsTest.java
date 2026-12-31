package forge.web;

import forge.localinstance.properties.ForgeConstants;
import forge.util.CardTranslation;
import forge.util.Lang;
import forge.util.TextTranslation;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** The descriptions of the Quest's duels and of the puzzles are English in their files. texts-pt-BR.txt must keep up with them. */
public class ContentTextsTest {
    /** Words that give away a sentence left in English, and that no card name in these texts has in lower case. */
    private static final Pattern ENGLISH = Pattern.compile("\\b(you|your|assume (?:that|the|you)|deck with|theme|cards that|has|win)\\b");

    @BeforeClass
    public void portuguese() {
        WebTestSupport.initModel();
        CardTranslation.preloadTranslation("pt-BR", ForgeConstants.LANG_DIR);
    }

    @AfterClass(alwaysRun = true)
    public void english() {
        CardTranslation.preloadTranslation("en-US", ForgeConstants.LANG_DIR);
    }

    private static void check(final String folder, final String field) throws Exception {
        final List<String> missing = new ArrayList<>();
        int read = 0;
        final List<File> files;
        try (Stream<Path> found = Files.walk(Path.of(folder))) {
            files = found.map(Path::toFile).filter(File::isFile).toList();
        }
        for (final File file : files) {
            for (final String line : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).split("\\R")) {
                if (line.startsWith(field)) {
                    read++;
                    final String shown = TextTranslation.translate(line.substring(field.length()).trim().replace("\\n", "\n"));
                    if (ENGLISH.matcher(shown).find()) {
                        missing.add(file.getName() + ": " + shown);
                    }
                }
            }
        }
        Assert.assertTrue(read > 100, "Only " + read + " descriptions were read in " + folder);
        Assert.assertTrue(missing.isEmpty(), missing.size() + " texts are still English:\n" + String.join("\n", missing));
    }

    @Test
    public void duelsAreTranslated() throws Exception {
        check(ForgeConstants.RES_DIR + "quest/duels", "Description=");
    }

    // Most of these files describe a duel with the name of another deck file, which is no text
    @Test
    public void duelsOfTheOtherWorldsAreTranslated() throws Exception {
        check(ForgeConstants.RES_DIR + "quest/world", "Description=");
    }

    @Test
    public void puzzlesAreTranslated() throws Exception {
        check(ForgeConstants.PUZZLE_DIR, "Description:");
    }

    private static final Pattern PROMPT = Pattern.compile("\\b(?:TgtPrompt|ChoiceTitle|SelectPrompt|ListTitle|AnnounceTitle|OptionQuestion|OptionalPrompt|ChoicePrompt)\\$ ([^|\\n]+)");

    /** New cards bring new prompts, so a few may be English. Many mean that the translation stopped working. */
    @Test
    public void choicePromptsOfTheCardsAreTranslated() throws Exception {
        final Lang portuguese = Lang.initInstance("pt-BR");
        try {
            final Set<String> prompts = new HashSet<>();
            try (Stream<Path> files = Files.walk(Path.of(ForgeConstants.RES_DIR, "cardsfolder"))) {
                for (final Path file : files.filter(f -> f.toString().endsWith(".txt")).toList()) {
                    final Matcher m = PROMPT.matcher(Files.readString(file));
                    while (m.find()) {
                        prompts.add(m.group(1).trim());
                    }
                }
            }
            Assert.assertTrue(prompts.size() > 2000, "Only " + prompts.size() + " prompts were read");
            final List<String> missing = prompts.stream().filter(p -> portuguese.translateTargetPrompt(p).equals(p)).sorted().toList();
            Assert.assertTrue(missing.size() < prompts.size() / 20, missing.size() + " prompts are still English:\n" + String.join("\n", missing));
        } finally {
            Lang.initInstance("en-US");
        }
    }

    // Fails if a name put in a prompt breaks it, or if the card's name before it does
    @Test
    public void aPromptKeepsTheNamesInIt() {
        final Lang portuguese = Lang.initInstance("pt-BR");
        try {
            Assert.assertEquals(portuguese.translateTargetPrompt("Do you want Grizzly Bears to get +3/+3?"), "Quer que Grizzly Bears receba +3/+3?");
            Assert.assertEquals(portuguese.translateTargetPrompt("Fireball (12) - Cannot target this card (power limit exceeded)"),
                    "Fireball (12) - Este card não pode ser alvo (passa do limite de poder)");
            Assert.assertEquals(portuguese.translateCostDescription("another creature or artifact"), "outra criatura ou artefato");
        } finally {
            Lang.initInstance("en-US");
        }
    }
}
