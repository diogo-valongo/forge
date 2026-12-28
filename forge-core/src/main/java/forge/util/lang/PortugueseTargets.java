package forge.util.lang;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates the target prompts of the card scripts ("Select target creature an opponent controls") to Portuguese. The scripts hold more than two
 * thousand of them, nearly all with the same few parts, so the parts are translated. A prompt with an unknown part is left as it is.
 */
final class PortugueseTargets {

    private PortugueseTargets() {
    }

    /** A noun in the singular and the plural, and whether it is feminine. */
    private record Noun(String one, String many, boolean feminine) {
    }

    /** An adjective in its four forms. */
    private record Adjective(String he, String hes, String she, String shes) {
        static Adjective ending(final String stem) {
            return new Adjective(stem + "o", stem + "os", stem + "a", stem + "as");
        }

        static Adjective same(final String one, final String many) {
            return new Adjective(one, many, one, many);
        }

        String of(final boolean feminine, final boolean many) {
            return feminine ? many ? shes : she : many ? hes : he;
        }
    }

    private static final Pattern PROMPT = Pattern.compile("(?:Select|Choose) (target|another target|any target|any other target|up to (?:one|two|three|four|five|X)(?: other)? targets?"
            + "|(?:one|two|three|four|five|X) targets?|any number of targets?|an?) ?(.*?)\\.?", Pattern.CASE_INSENSITIVE);

    private static final Map<String, Noun> NOUNS = Map.ofEntries(
            Map.entry("creature", new Noun("criatura", "criaturas", true)),
            Map.entry("permanent", new Noun("permanente", "permanentes", true)),
            Map.entry("land", new Noun("terreno", "terrenos", false)),
            Map.entry("artifact", new Noun("artefato", "artefatos", false)),
            Map.entry("enchantment", new Noun("encantamento", "encantamentos", false)),
            Map.entry("planeswalker", new Noun("planeswalker", "planeswalkers", false)),
            Map.entry("player", new Noun("jogador", "jogadores", false)),
            Map.entry("opponent", new Noun("oponente", "oponentes", false)),
            Map.entry("spell", new Noun("mágica", "mágicas", true)),
            Map.entry("ability", new Noun("habilidade", "habilidades", true)),
            Map.entry("card", new Noun("card", "cards", false)),
            Map.entry("token", new Noun("ficha", "fichas", true)),
            Map.entry("instant", new Noun("mágica instantânea", "mágicas instantâneas", true)),
            Map.entry("sorcery", new Noun("feitiço", "feitiços", false)),
            Map.entry("instantsorcery", new Noun("mágica instantânea ou feitiço", "mágicas instantâneas ou feitiços", true)),
            Map.entry("instantsorcerycard", new Noun("card de mágica instantânea ou feitiço", "cards de mágica instantânea ou feitiço", false)),
            Map.entry("battle", new Noun("batalha", "batalhas", true)),
            Map.entry("vehicle", new Noun("veículo", "veículos", false)),
            Map.entry("equipment", new Noun("equipamento", "equipamentos", false)),
            Map.entry("aura", new Noun("aura", "auras", true)));

    private static final Map<String, Adjective> ADJECTIVES = Map.ofEntries(
            Map.entry("attacking", Adjective.same("atacante", "atacantes")),
            Map.entry("blocking", new Adjective("bloqueador", "bloqueadores", "bloqueadora", "bloqueadoras")),
            Map.entry("tapped", Adjective.ending("virad")),
            Map.entry("untapped", Adjective.ending("desvirad")),
            Map.entry("legendary", Adjective.ending("lendári")),
            Map.entry("nonlegendary", Adjective.ending("não lendári")),
            Map.entry("basic", Adjective.ending("básic")),
            Map.entry("nonbasic", Adjective.ending("não básic")),
            Map.entry("nonland", Adjective.same("que não seja terreno", "que não sejam terrenos")),
            Map.entry("noncreature", Adjective.same("que não seja criatura", "que não sejam criaturas")),
            Map.entry("nonartifact", Adjective.same("que não seja artefato", "que não sejam artefatos")),
            Map.entry("nontoken", Adjective.same("que não seja ficha", "que não sejam fichas")),
            Map.entry("white", Adjective.ending("branc")),
            Map.entry("blue", Adjective.same("azul", "azuis")),
            Map.entry("black", Adjective.ending("pret")),
            Map.entry("red", Adjective.ending("vermelh")),
            Map.entry("green", Adjective.same("verde", "verdes")),
            Map.entry("nonwhite", Adjective.ending("não branc")),
            Map.entry("nonblue", Adjective.same("não azul", "não azuis")),
            Map.entry("nonblack", Adjective.ending("não pret")),
            Map.entry("nonred", Adjective.ending("não vermelh")),
            Map.entry("nongreen", Adjective.same("não verde", "não verdes")),
            Map.entry("colorless", Adjective.same("incolor", "incolores")),
            Map.entry("multicolored", Adjective.ending("multicolorid")));

    private static final Map<String, String> ENDINGS = Map.ofEntries(
            Map.entry("you control", "que você controla"),
            Map.entry("you don't control", "que você não controla"),
            Map.entry("an opponent controls", "que um oponente controla"),
            Map.entry("your opponents control", "que seus oponentes controlam"),
            Map.entry("defending player controls", "que o jogador defensor controla"),
            Map.entry("that player controls", "que aquele jogador controla"),
            Map.entry("in your graveyard", "no seu cemitério"),
            Map.entry("from your graveyard", "do seu cemitério"),
            Map.entry("in a graveyard", "em um cemitério"),
            Map.entry("from a graveyard", "de um cemitério"),
            Map.entry("in an opponent's graveyard", "no cemitério de um oponente"),
            Map.entry("from an opponent's graveyard", "do cemitério de um oponente"),
            Map.entry("with flying", "com voar"),
            Map.entry("without flying", "sem voar"),
            Map.entry("to distribute damage to", "para distribuir o dano"),
            Map.entry("to distribute counters to", "para distribuir os marcadores"),
            Map.entry("to prevent damage to", "para prevenir o dano"));

    private static final Pattern MEASURE = Pattern.compile("with (power|toughness|mana value|converted mana cost|cmc) (\\d+|X) or (less|greater)");

    private static final Map<String, String> COUNTS = Map.of("one", "um", "two", "dois", "three", "três", "four", "quatro", "five", "cinco", "X", "X");

    static String translate(final String prompt) {
        final Matcher m = PROMPT.matcher(prompt.trim());
        if (!m.matches()) {
            return prompt;
        }
        final String count = m.group(1);
        // These two types are named together so often that they count as one noun
        final String what = m.group(2).trim().replaceAll("instant or sorcery card", "instantsorcerycard").replaceAll("instant or sorcery( spell)?", "instantsorcery");
        if (count.startsWith("any ") && !count.startsWith("any number")) {
            final String ending = what.isEmpty() ? "" : ENDINGS.get(what);
            return ending == null ? prompt : ("Escolha " + (count.contains("other") ? "qualquer outro alvo " : "qualquer alvo ") + ending).trim();
        }
        final boolean targeted = count.contains("target");
        final boolean many = count.contains("two") || count.contains("three") || count.contains("four") || count.contains("five") || count.contains("X")
                || count.contains("number");
        final Phrase phrase = phrase(what, targeted, many);
        return phrase == null ? prompt : "Escolha " + (phrase.plural && !many ? "" : counted(count, phrase.feminine)) + phrase.text;
    }

    private record Phrase(String text, boolean feminine, boolean plural) {
    }

    private static String counted(final String count, final boolean feminine) {
        if (count.startsWith("any number")) {
            return feminine ? "quantas quiser: " : "quantos quiser: ";
        }
        if (count.startsWith("another")) {
            return feminine ? "outra " : "outro ";
        }
        String number = "um";
        for (final String word : count.split(" ")) {
            number = COUNTS.getOrDefault(word, number);
        }
        if (feminine) {
            number = switch (number) {
                case "um" -> "uma";
                case "dois" -> "duas";
                default -> number;
            };
        }
        final boolean one = number.startsWith("um");
        final String other = !count.contains("other") ? "" : one ? feminine ? "outra " : "outro " : feminine ? "outras " : "outros ";
        return (count.startsWith("up to") ? "até " : "") + number + " " + other;
    }

    /** What is chosen: one or more nouns with their adjectives, then whose or which. Null when a part is unknown. */
    private static Phrase phrase(final String what, final boolean targeted, final boolean many) {
        final List<String> words = new ArrayList<>(Arrays.asList(what.split(" ")));
        final StringBuilder ending = new StringBuilder();
        // The longest ending that is known. "creature with flying you control" has two
        int end = words.size();
        for (int from = 1; from < end; from++) {
            final String known = ending(String.join(" ", words.subList(from, end)));
            if (known != null) {
                ending.insert(0, " " + known);
                end = from;
                from = 0;
            }
        }
        final List<Phrase> nouns = new ArrayList<>();
        List<String> part = new ArrayList<>();
        for (int i = 0; i <= end; i++) {
            final String word = i < end ? words.get(i) : "or";
            final boolean comma = word.endsWith(",");
            // In "attacking or blocking creature" the "or" joins adjectives, not nouns
            final boolean joins = "or".equals(word) && !(i < end && !part.isEmpty() && ADJECTIVES.containsKey(part.get(part.size() - 1)));
            if (!joins) {
                part.add(comma ? word.substring(0, word.length() - 1) : word);
            }
            if ((joins || comma) && !part.isEmpty()) {
                final Phrase noun = noun(part, many);
                if (noun == null) {
                    return null;
                }
                nouns.add(noun);
                part = new ArrayList<>();
            }
        }
        if (nouns.isEmpty()) {
            return null;
        }
        // In "artifact or creature card" the card belongs to both nouns, which this does not handle
        if (nouns.size() > 1 && words.get(end - 1).matches("(card|spell|token)s?")) {
            return null;
        }
        final StringBuilder text = new StringBuilder(nouns.get(0).text);
        for (int i = 1; i < nouns.size(); i++) {
            text.append(i == nouns.size() - 1 ? " ou " : ", ").append(nouns.get(i).text);
        }
        return new Phrase(text + (targeted ? " alvo" : "") + ending, nouns.get(0).feminine, nouns.get(0).plural);
    }

    private static String ending(final String text) {
        final Matcher m = MEASURE.matcher(text);
        if (m.matches()) {
            final String what = switch (m.group(1)) {
                case "power" -> "poder ";
                case "toughness" -> "resistência ";
                default -> "valor de mana ";
            };
            return "com " + what + m.group(2) + ("less".equals(m.group(3)) ? " ou menos" : " ou mais");
        }
        return ENDINGS.get(text);
    }

    private static Phrase noun(final List<String> words, final boolean many) {
        final int last = words.size() - 1;
        final Noun noun = noun(words.get(last));
        if (noun == null) {
            return null;
        }
        final boolean plural = many || !words.get(last).equals(singular(words.get(last)));
        final StringBuilder kind = new StringBuilder();
        final StringBuilder adjectives = new StringBuilder();
        for (int i = 0; i < last; i++) {
            final String word = words.get(i);
            final Adjective adjective = ADJECTIVES.get(word.toLowerCase());
            if ("or".equals(word)) {
                adjectives.append(" ou");
            } else if (adjective != null) {
                adjectives.append(' ').append(adjective.of(noun.feminine, plural));
            } else if (noun(word) != null) {
                // "creature card" and "artifact creature": the first noun says which kind
                final boolean of = "card".equals(noun.one) || "mágica".equals(noun.one) || "ficha".equals(noun.one);
                kind.append(of ? " de " : " ").append(noun(word).one);
            } else {
                return null;
            }
        }
        return new Phrase((plural ? noun.many : noun.one) + kind + adjectives, noun.feminine, plural);
    }

    private static Noun noun(final String word) {
        return NOUNS.get(singular(word.toLowerCase()));
    }

    private static String singular(final String word) {
        return word.endsWith("ies") ? word.substring(0, word.length() - 3) + "y" : word.endsWith("s") ? word.substring(0, word.length() - 1) : word;
    }
}
