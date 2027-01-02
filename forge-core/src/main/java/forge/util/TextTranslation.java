package forge.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates content that the code and the data files hold in English, such as the stories of a game mode. The translations are
 * looked up by the English text, in res/languages/texts-(language).txt, so the English sources stay as they are. A text with no
 * translation is shown in English.
 */
public final class TextTranslation {
    /** Where one text may end and the next begin, in a text that the game put together from several. */
    private static final Pattern BOUNDARY = Pattern.compile("(?<=[.!?:])\\s+|(?<=[.!?][\"')])\\s+|\\s*\\n\\s*| - ");
    private static final Pattern ARGUMENT = Pattern.compile("\\{(\\d)\\}");

    private record Template(Pattern english, String translated) { }

    private record Texts(Map<String, String> exact, List<Template> templates) { }

    private static final Texts NONE = new Texts(Map.of(), List.of());
    private static volatile Texts texts = NONE;
    /** Parts of rules text, by the English part. See forge.util.lang.PortugueseRules. */
    private static volatile Map<String, String> rules = Map.of();

    private TextTranslation() {
    }

    /** Reads the language's texts. A language without a file has none. */
    static void load(final String language, final String languagesDirectory) {
        rules = loadRules(Paths.get(languagesDirectory + "rules-" + language + ".txt"));
        final Path file = Paths.get(languagesDirectory + "texts-" + language + ".txt");
        if (!Files.exists(file)) {
            texts = NONE;
            return;
        }
        final Map<String, String> exact = new HashMap<>();
        final List<Template> templates = new ArrayList<>();
        try {
            for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                final int tab = line.indexOf('\t');
                if (tab <= 0 || line.startsWith("#")) {
                    continue;
                }
                final String english = line.substring(0, tab).replace("\\n", "\n");
                final String translated = line.substring(tab + 1).replace("\\n", "\n");
                if (ARGUMENT.matcher(english).find()) {
                    templates.add(new Template(pattern(english), translated));
                } else {
                    exact.put(key(english), translated);
                }
            }
        } catch (final IOException e) {
            System.err.println("Error reading translation file: " + file.getFileName());
        }
        texts = new Texts(exact, templates);
    }

    private static Map<String, String> loadRules(final Path file) {
        if (!Files.exists(file)) {
            return Map.of();
        }
        final Map<String, String> read = new HashMap<>();
        try {
            for (final String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                final int tab = line.indexOf('\t');
                if (tab > 0 && !line.startsWith("#")) {
                    read.put(line.substring(0, tab), line.substring(tab + 1));
                }
            }
        } catch (final IOException e) {
            System.err.println("Error reading translation file: " + file.getFileName());
        }
        return read;
    }

    public static boolean hasRules() {
        return !rules.isEmpty();
    }

    /** The translation of a part of rules text, or null. */
    public static String rule(final String english) {
        return rules.get(english);
    }

    private static String key(final String english) {
        return english.toLowerCase(Locale.ROOT);
    }

    /** A mana symbol such as {1} is read as an argument too, and comes back as it was. */
    private static Pattern pattern(final String english) {
        final Set<String> seen = new HashSet<>();
        final StringBuilder regex = new StringBuilder();
        final Matcher m = ARGUMENT.matcher(english);
        int end = 0;
        while (m.find()) {
            regex.append(Pattern.quote(english.substring(end, m.start()))).append(seen.add(m.group(1)) ? "(?<a" + m.group(1) + ">.+?)" : "\\k<a" + m.group(1) + ">");
            end = m.end();
        }
        return Pattern.compile(regex.append(Pattern.quote(english.substring(end))).toString());
    }

    /** The text in the player's language. Parts that have no translation stay as they are. */
    public static String translate(final String text) {
        final Texts now = texts;
        if (text == null || text.isBlank() || now == NONE) {
            return text;
        }
        final String whole = lookUp(now, text);
        if (whole != null) {
            return whole;
        }
        // The game joins texts, such as an effect's name and what it does: translate the longest known run from each start
        final List<int[]> gaps = new ArrayList<>();
        final Matcher m = BOUNDARY.matcher(text);
        while (m.find()) {
            gaps.add(new int[] { m.start(), m.end() });
        }
        if (gaps.isEmpty()) {
            return text;
        }
        gaps.add(new int[] { text.length(), text.length() });
        final StringBuilder out = new StringBuilder();
        int start = 0;
        int gap = 0;
        while (gap < gaps.size()) {
            int last = gap;
            String found = null;
            for (int g = gaps.size() - 1; g >= gap && found == null; g--) {
                found = lookUp(now, text.substring(start, gaps.get(g)[0]));
                last = found == null ? gap : g;
            }
            final int[] end = gaps.get(last);
            out.append(found == null ? text.substring(start, end[0]) : found).append(text, end[0], end[1]);
            start = end[1];
            gap = last + 1;
        }
        return out.toString();
    }

    /** Whether no argument runs into a next sentence, which has a translation of its own. */
    private static boolean oneSentence(final Matcher m) {
        for (int i = 1; i <= m.groupCount(); i++) {
            if (BOUNDARY.matcher(m.group(i)).find()) {
                return false;
            }
        }
        return true;
    }

    private static String lookUp(final Texts now, final String text) {
        final String exact = now.exact().get(key(text));
        if (exact != null) {
            return exact;
        }
        for (final Template template : now.templates()) {
            final Matcher m = template.english().matcher(text);
            if (m.matches() && oneSentence(m)) {
                final Matcher argument = ARGUMENT.matcher(template.translated());
                final StringBuilder out = new StringBuilder();
                int end = 0;
                while (argument.find()) {
                    out.append(template.translated(), end, argument.start()).append(translate(m.group("a" + argument.group(1))));
                    end = argument.end();
                }
                return out.append(template.translated().substring(end)).toString();
            }
        }
        return null;
    }
}
