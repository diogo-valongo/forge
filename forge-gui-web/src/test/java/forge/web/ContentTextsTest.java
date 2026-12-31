package forge.web;

import forge.localinstance.properties.ForgeConstants;
import forge.util.CardTranslation;
import forge.util.TextTranslation;
import org.testng.Assert;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** The descriptions of the Quest's duels and of the puzzles are English in their files. texts-pt-BR.txt must keep up with them. */
public class ContentTextsTest {
    /** Words that give away a sentence left in English, and that no card name in these texts has in lower case. */
    private static final Pattern ENGLISH = Pattern.compile("\\b(you|your|assume|deck with|theme|cards that|has|win)\\b");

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
        for (final File file : new File(folder).listFiles(File::isFile)) {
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

    @Test
    public void puzzlesAreTranslated() throws Exception {
        check(ForgeConstants.PUZZLE_DIR, "Description:");
    }
}
