package forge.util.lang;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import forge.util.TextTranslation;

/**
 * Translates to Portuguese the rules text that the card scripts and the engine word themselves, for which a card's printed text has no line.
 * A text is taken apart (lines, sentences, costs, conditions, quoted abilities, reminders) and its parts are looked up in res/languages/rules-pt-BR.txt.
 * A text with a part that is not there is not translated at all, so no sentence mixes the two languages.
 *
 * <p>In the file ~ is the card itself, and &lt;M1&gt;, &lt;P1&gt;, &lt;N1&gt; and &lt;Q1&gt; stand for mana, power/toughness, a number and a quoted ability.
 * The prefix of a part says where it belongs: T| a condition ("When ~ dies"), C| a cost, W| an ability word and E| what follows a condition.
 */
final class PortugueseRules {
    private static final String MARKERS = "CARDNAME|NICKNAME|ORIGINALHOST|EFFECTSOURCE";
    /** "Lightning Bolt (32)", as the stack names a card. */
    private static final String NUMBERED = "(?!(?:When|Whenever|If|As|At|Until|Target|Put|Return|Exile|Sacrifice|Destroy|Tap|Untap|The next) )\\p{Lu}[\\p{L}'-]*"
            + "(?: (?:\\p{Lu}[\\p{L}',-]*|of|the|and|to|in|from|for|o|a|os|as|e|de|do|da|dos|das))* \\(\\d+\\)";
    private static final Pattern THIS = Pattern.compile("\\b[Tt]his (creature|land|artifact|enchantment|Aura|Equipment|Vehicle|permanent|card|spell|Saga|token|Spacecraft)\\b");
    private static final Map<String, String> THIS_ONE = Map.of("creature", "esta criatura", "Aura", "esta Aura", "permanent", "esta permanente", "spell", "esta mágica",
            "Saga", "esta Saga", "token", "esta ficha", "Spacecraft", "esta Espaçonave");
    private static final Pattern SLOT = Pattern.compile("\\{[^}]+\\}(?:\\{[^}]+\\})*|[+\\-]\\d+/[+\\-]\\d+|\\d+/\\d+|\\d+");
    private static final Pattern FILLED = Pattern.compile("<[MPN](\\d+)>");
    private static final Pattern SENTENCES = Pattern.compile("(?<=[.!])\\s+(?=[A-Z~{])");
    private static final String CONDITION = "(?:When|Whenever|At|If|During|As long as|Until)[^,.]*";
    private static final Pattern CONDITIONAL = Pattern.compile("(" + CONDITION + "), (.+)");
    private static final Pattern CONDITION_ALONE = Pattern.compile("(" + CONDITION + "),?");
    private static final Pattern HEADING = Pattern.compile("(.{3,}?)(:| —)");
    private static final Pattern LEVEL_STATS = Pattern.compile("(?:C\\|)?(LEVEL|STATION) ([\\d+–-]+(?: [+]?\\d+/[+]?\\d+)?(?: (?:\\{[^}]+\\})+)?)");
    private static final Pattern LEVEL = Pattern.compile("(LEVEL|STATION) ([\\d+–-]+(?: [+]?\\d+/[+]?\\d+)?) (.+)");
    private static final Pattern BRACKETED = Pattern.compile("(.+)( \\[(?:[+-]?\\d+/[+-]?\\d+|[+]?[A-Z]?\\d*)\\])");
    private static final Pattern CLAUSE = Pattern.compile("[A-Z~][^.]* [^.]*,");
    private static final Pattern REMINDED = Pattern.compile("([^\"(]*\\([^()\"]*\\)) ([A-Z~{].+)");
    private static final Pattern REMINDER_OPEN = Pattern.compile("([^()]{8,}) (\\([^()]*\\.)");
    private static final Pattern REMINDER_LAST = Pattern.compile("(.+?)\\s*(\\([^()]*\\))");
    private static final Pattern ROOMS = Pattern.compile("\\(Leads to: (.+)\\)");
    /** ",,," is a line break in the card scripts. */
    private static final Pattern LINE = Pattern.compile("(?<=\\n)|(?<!,)(?=,,,)|(?<=,,,)(?!,)");
    private static final Pattern CARD_NAME = Pattern.compile("• \\p{Lu}[\\p{L}'-]*(?:,? (?:\\p{Lu}[\\p{L}'-]*|of|the))+");
    private static final Pattern DICE = Pattern.compile("([\\d+]+(?:[-–—]\\d+)?\\+? [—|] )(.+)");
    private static final Pattern LOYALTY = Pattern.compile("(\\[?[+\\-−–]?(?:\\d+|X)\\]?): ?(.+)");
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern ABILITY_WORD = Pattern.compile("([^—\"]{2,40}) — (.+)");
    private static final Pattern KEYWORDS = Pattern.compile("[A-Za-z' ]+(?:, [a-z' ]+)+");
    private static final Pattern MANA = Pattern.compile("(?:\\{[^}]+\\})+");
    private static final Pattern PARTNER = Pattern.compile("\\(When (?:this creature|~) enters, target player may put (.+?) into their hand from their library, then shuffle\\.\\)");
    private static final Pattern AFTER_CONDITION = Pattern.compile("((?:Toda vez que|Quando|Enquanto|No início|Se) [^.,\\n\"]*, )(Você|Aquel[ea]|Cada|Compre|Crie|Coloque|Devolva|Exile|Ela|Ele|Seu|Sua"
            + "|Conforme|Procure|Anexe|Desvire|Vire|Qualquer|Descarte|Destrua|Sacrifique)\\b");

    private PortugueseRules() {
    }

    /**
     * @param text the English text
     * @param names how the text may name the card, the longest first
     * @param shown the card's name for the player, or null when it is not known
     * @return the text in Portuguese, or null when a part of it is not known
     */
    static String translate(final String text, final List<String> names, final String shown) {
        if (text == null || text.length() > 2000 || !TextTranslation.hasRules()) {
            return null;
        }
        final StringBuilder own = new StringBuilder(MARKERS + "|" + NUMBERED);
        for (final String name : names) {
            if (name.length() > 2) {
                own.append("|(?<![\\p{L}\\d_])").append(Pattern.quote(name)).append("(?![\\p{L}\\d_])");
            }
        }
        String said = null;
        final Matcher m = Pattern.compile(own.toString()).matcher(text);
        final StringBuilder plain = new StringBuilder();
        while (m.find()) {
            final String called = names.contains(m.group()) && shown != null ? shown : m.group();
            if (said == null) {
                said = called;
            } else if (!said.equals(called) && said.matches(NUMBERED) && called.matches(NUMBERED)) {
                return null; // two cards
            }
            m.appendReplacement(plain, "~");
        }
        m.appendTail(plain);
        final StringBuilder out = new StringBuilder();
        for (final String line : LINE.split(plain)) {
            final String trimmed = normal(line.trim());
            if (trimmed.matches(",*")) {
                out.append(line);
                continue;
            }
            String done = part(trimmed, 0);
            if (done == null) {
                return null;
            }
            done = finished(named(trimmed, done, false));
            out.append(line, 0, line.length() - line.stripLeading().length());
            out.append(done.replace("~", said != null ? said : shown != null ? shown : "esta permanente"))
                    .append(line, line.stripTrailing().length(), line.length());
        }
        return out.toString();
    }

    private static String normal(final String text) {
        return text.trim().replaceAll("\\s+", " ").replaceAll("(?<=[a-z]\\.)(?=[A-Z][a-z])", " ").replaceAll("(?<=[a-z]),(?=[a-z])", ", ").replace('’', '\'')
                .replace("enters the battlefield under your control", "enters under your control").replace("enters the battlefield", "enters");
    }

    private static String finished(final String text) {
        final String joined = text.replaceAll("\\.?,? depois, ?", " e depois ").replace("., ", ", ");
        return AFTER_CONDITION.matcher(joined).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + lower(m.group(2))));
    }

    /** "this creature" is looked up as ~, and comes back as "esta criatura". */
    private static String named(final String english, final String translated, final boolean quoted) {
        if (!translated.contains("~") || english.contains("~")) {
            return translated;
        }
        final Matcher m = THIS.matcher(quoted ? english : english.replaceAll("\"[^\"]*\"", ""));
        if (!m.find()) {
            return translated;
        }
        // The translations write about ~ in the feminine, so "este artefato" would not agree with them
        final String one = THIS_ONE.getOrDefault(m.group(1), !quoted ? null : "card".equals(m.group(1)) ? "este card" : "esta permanente");
        if (one == null) {
            return translated;
        }
        return translated.replaceAll("\\b([Dd])e ~", "$1" + one).replaceAll("\\bEm ~", "N" + one).replaceAll("\\bem ~", "n" + one)
                .replaceAll("(^|[.!?:\"“(] ?|[—•] )~", "$1" + upper(one)).replace("~", one);
    }

    private static String lower(final String text) {
        return text.startsWith("~") || text.startsWith("{") || text.startsWith("ABILITY") ? text : text.substring(0, 1).toLowerCase() + text.substring(1);
    }

    private static String upper(final String text) {
        return text.substring(0, 1).toUpperCase() + text.substring(1);
    }

    private static String look(final String english) {
        final Matcher partner = PARTNER.matcher(english);
        if (partner.matches()) {
            return "(Quando esta criatura entrar, o jogador alvo pode colocar " + partner.group(1) + ", do próprio grimório, na própria mão e depois embaralhar.)";
        }
        final String exact = TextTranslation.rule(english);
        if (exact != null) {
            return exact;
        }
        final List<String> values = new ArrayList<>();
        final Matcher m = SLOT.matcher(english);
        final StringBuilder key = new StringBuilder();
        while (m.find()) {
            final String value = m.group();
            if (value.equals("1") || value.equals("{T}") || value.equals("{Q}")) {
                continue;
            }
            values.add(value);
            m.appendReplacement(key, "<" + (value.startsWith("{") ? 'M' : value.contains("/") ? 'P' : 'N') + values.size() + ">");
        }
        if (values.isEmpty()) {
            return null;
        }
        final String general = TextTranslation.rule(m.appendTail(key).toString());
        return general == null ? null : FILLED.matcher(general).replaceAll(slot -> Matcher.quoteReplacement(values.get(Integer.parseInt(slot.group(1)) - 1)));
    }

    /** All the parts, or null when one has no translation. */
    private static List<String> parts(final int depth, final String... english) {
        final List<String> out = new ArrayList<>();
        for (final String one : english) {
            final String translated = part(one, depth + 1);
            if (translated == null) {
                return null;
            }
            out.add(translated);
        }
        return out;
    }

    private static String wrap(final String before, final String english, final String after, final int depth) {
        final String translated = part(english, depth + 1);
        return translated == null ? null : before + translated + after;
    }

    private static String part(final String english, final int depth) {
        if (english.isEmpty() || depth > 12) {
            return null;
        }
        final String known = look(english);
        if (known != null) {
            return known;
        }
        if (english.startsWith("C|")) {
            final String cost = cost(english.substring(2));
            if (cost != null) {
                return cost;
            }
        }
        if (english.contains("\\n")) {
            final List<String> lines = parts(depth, english.replaceAll("^(?:\\\\n| )+", "").split("(?:\\\\n| )*\\\\n(?:\\\\n| )*"));
            return lines == null ? null : String.join("\\n", lines);
        }
        Matcher m = HEADING.matcher(english);
        if (m.matches() && (m.group(2).equals(":") || m.group(1).split(" ").length <= 6 && !m.group(1).matches(".*(?:\\b[Cc]hoose\\b|,).*"))) {
            return wrap("", (m.group(2).equals(":") ? "C|" : "W|") + m.group(1), m.group(2), depth);
        }
        m = LEVEL_STATS.matcher(english);
        if (m.matches()) {
            return level(m.group(1)) + m.group(2);
        }
        m = LEVEL.matcher(english);
        if (m.matches()) {
            return wrap(level(m.group(1)) + m.group(2) + " ", m.group(3), "", depth);
        }
        m = BRACKETED.matcher(english);
        if (m.matches()) {
            return wrap("", m.group(1), m.group(2), depth);
        }
        m = CONDITION_ALONE.matcher(english);
        if (m.matches() && !m.group(1).endsWith("~")) {
            return wrap("", "T|" + m.group(1), english.endsWith(",") ? "," : "", depth);
        }
        if (CLAUSE.matcher(english).matches()) {
            final String clause = part(english.substring(0, english.length() - 1) + ".", depth + 1);
            return clause == null ? null : clause.replaceFirst("\\.+$", "") + ",";
        }
        m = REMINDED.matcher(english);
        if (m.matches()) {
            final List<String> both = parts(depth, m.group(1), m.group(2));
            return both == null ? null : String.join(" ", both);
        }
        m = REMINDER_OPEN.matcher(english);
        if (m.matches()) {
            final List<String> both = parts(depth, m.group(1), m.group(2) + ")");
            return both == null ? null : both.get(0) + " " + both.get(1).substring(0, both.get(1).length() - 1);
        }
        m = ROOMS.matcher(english);
        if (m.matches()) {
            final List<String> rooms = new ArrayList<>();
            for (final String room : m.group(1).split(", ")) {
                final String name = look("W|" + room);
                rooms.add(name == null ? room : name);
            }
            return "(Leva a: " + String.join(", ", rooms) + ")";
        }
        if (english.startsWith("• ")) {
            // A list of card names stays as it is
            return CARD_NAME.matcher(english).matches() ? english : wrap("• ", english.substring(2), "", depth);
        }
        m = DICE.matcher(english);
        if (m.matches()) {
            return wrap(m.group(1), m.group(2), "", depth);
        }
        m = LOYALTY.matcher(english);
        if (m.matches()) {
            return wrap(m.group(1) + ": ", m.group(2), "", depth);
        }
        if (english.startsWith("(") && english.endsWith(")") && english.lastIndexOf('(') == 0) {
            return wrap("(", english.substring(1, english.length() - 1), ")", depth);
        }
        if (!english.contains("<Q") && QUOTED.matcher(english).find()) {
            return quoted(english, depth);
        }
        if (THIS.matcher(english).find()) {
            final String translated = part(THIS.matcher(english).replaceAll("~"), depth + 1);
            if (translated != null) {
                return translated;
            }
        }
        m = REMINDER_LAST.matcher(english);
        if (m.matches()) {
            final String before = part(m.group(1), depth + 1);
            final String exact = before == null ? null : look(m.group(2));
            final String reminder = before == null || exact != null ? exact : part(m.group(2), depth + 1);
            return reminder == null ? null : before + " " + reminder;
        }
        if (english.contains("\"")) {
            return null;
        }
        final String[] sentences = SENTENCES.split(english);
        if (sentences.length > 1) {
            final List<String> all = parts(depth, sentences);
            return all == null ? null : String.join(" ", all);
        }
        m = ABILITY_WORD.matcher(english);
        if (m.matches()) {
            final String word = look("W|" + m.group(1));
            return word == null ? null : wrap(word + " — ", m.group(2), "", depth);
        }
        if (KEYWORDS.matcher(english).matches()) {
            final String keywords = keywords(english);
            if (keywords != null) {
                return keywords;
            }
        }
        final int colon = english.indexOf(": ");
        if (colon > 0 && english.indexOf(": ", colon + 1) < 0) {
            final String cost = part("C|" + english.substring(0, colon), depth + 1);
            return cost == null ? null : wrap(cost + ": ", english.substring(colon + 2), "", depth);
        }
        m = CONDITIONAL.matcher(english);
        if (m.matches()) {
            final String condition = look("T|" + m.group(1));
            if (condition == null) {
                return null;
            }
            final String effect = look("E|" + m.group(2));
            final String then = effect != null ? effect : part(upper(m.group(2)), depth + 1);
            return then == null ? null : condition + ", " + (Character.isLowerCase(m.group(2).charAt(0)) || effect == null ? lower(then) : then);
        }
        return null;
    }

    private static String level(final String word) {
        return "LEVEL".equals(word) ? "NÍVEL " : "ESTAÇÃO ";
    }

    private static String quoted(final String english, final int depth) {
        final List<String> abilities = new ArrayList<>();
        final Matcher m = QUOTED.matcher(english);
        final StringBuilder outer = new StringBuilder();
        while (m.find()) {
            final String ability = part(m.group(1), depth + 1);
            if (ability == null) {
                return null;
            }
            abilities.add(named(m.group(1), ability, true));
            m.appendReplacement(outer, "<Q" + abilities.size() + ">");
        }
        String translated = part(m.appendTail(outer).toString(), depth + 1);
        for (int i = 0; i < abilities.size() && translated != null; i++) {
            translated = translated.replace("<Q" + (i + 1) + ">", "\"" + abilities.get(i) + "\"");
        }
        return translated;
    }

    private static String keywords(final String english) {
        final StringBuilder out = new StringBuilder();
        for (final String keyword : english.split(", ")) {
            final String translated = look(upper(keyword));
            if (translated == null) {
                return null;
            }
            out.append(out.isEmpty() ? translated : ", " + lower(translated));
        }
        return out.toString();
    }

    static String cost(final String english) {
        final StringBuilder out = new StringBuilder();
        for (final String one : english.split(", ")) {
            String translated = one;
            if (!MANA.matcher(one).matches()) {
                translated = look("C|" + one);
                translated = translated == null ? look("C|" + upper(one)) : translated;
                if (translated == null) {
                    return null;
                }
            }
            out.append(out.isEmpty() ? translated : ", " + lower(translated));
        }
        return out.toString();
    }
}
