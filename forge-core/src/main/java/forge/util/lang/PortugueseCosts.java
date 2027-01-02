package forge.util.lang;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a cost asks for, as the engine words it from the cost's parts ("Tap two untapped creatures you control"). The card's name is left as it is. */
final class PortugueseCosts {
    private PortugueseCosts() {
    }

    private static final String COUNT = "a|an|one|two|three|four|five|six|seven|eight|nine|ten|X|Y|\\d+";
    private static final Map<Pattern, Function<MatchResult, String>> PARTS = new LinkedHashMap<>();
    private static final Pattern COUNTED = Pattern.compile("(" + COUNT + ") (.+)");
    private static final Pattern MANA = Pattern.compile("(?:\\{[^}]+\\})+");
    /** The engine adds an "s" or "es" to a kind that is already in the plural, or that ends in a singular. */
    private static final Pattern DOUBLED = Pattern.compile("(s)(?:es|s)\\b");

    static {
        part("Behold (.+?)( and exile it)?", m -> with("Contemple ", thing(m.group(1)), m.group(2) == null ? "" : " e exile esse card"));
        part("Choose a creature type", m -> "Escolha um tipo de criatura");
        part("Add ((?:\\{[^}]+\\})+)", m -> "Adicione " + m.group(1));
        part("Deal (\\S+) damage to you", m -> "Receba " + m.group(1) + " pontos de dano");
        part("Discard your hand", m -> "Descarte sua mão");
        part("Discard the last card you drew this turn", m -> "Descarte o último card que você comprou neste turno");
        part("Discard (.+?)( at random)?", m -> with("Descarte ", thing(m.group(1).replace("(s) card", " card").replace(" cards with the same name cards", " cards with the same name")),
                m.group(2) == null ? "" : " ao acaso"));
        part("Draw (" + COUNT + ") [Cc]ards?", m -> "Compre " + counted(m.group(1), "card", "cards"));
        part("Mill (" + COUNT + ") cards?", m -> "Triture " + counted(m.group(1), "card", "cards"));
        part("Exert (.+)", m -> with("Exaura ", thing(m.group(1)), ""));
        part("Forage", m -> "Forrageie");
        part("Blight (\\S+)", m -> "Definhar " + m.group(1));
        part("Collect evidence (\\S+)", m -> "Colete evidência " + m.group(1));
        part("Exile (.+?) from (.+)", m -> from("Exile ", m.group(1), m.group(2)));
        part("Exile (.+)", m -> with("Exile ", thing(m.group(1)), ""));
        part("Gain control of (.+)", m -> with("Ganhe o controle de ", thing(m.group(1)), ""));
        part("Have an opponent gain (\\S+) life", m -> "Um oponente ganha " + m.group(1) + " pontos de vida");
        part("Get (" + COUNT + ") (\\w+) counters?", m -> "Receba " + counters(m.group(1), m.group(2)));
        part("Pay (\\S+) life for each card in your hand", m -> "Pague " + life(m.group(1)) + " para cada card na sua mão");
        part("Pay (\\S+) life", m -> "Pague " + life(m.group(1)));
        part("Pay life equal to (.+)'s power", m -> "Pague pontos de vida iguais ao poder de " + m.group(1));
        part("Pay (X )?((?:\\{[^}]+\\})+)", m -> "Pague " + (m.group(1) == null ? "" : m.group(1)) + m.group(2));
        part("Put (" + COUNT + ") (.+?) counters? on (.+)", m -> with("Coloque " + counters(m.group(1), m.group(2)) + " em ", thing(m.group(3)), ""));
        part("Put (.+?) from (.+?) (into|on the bottom of|on top of) (.+)", m -> {
            final String to = place(m.group(4));
            return to == null ? null : from("Coloque ", m.group(1), m.group(2), switch (m.group(3)) {
                case "into" -> " " + to.replaceFirst("^do ", "no ").replaceFirst("^da ", "na ");
                case "on top of" -> " no topo " + to;
                default -> " no fundo " + to;
            });
        });
        part("Remove (" + COUNT + ") (?:(.+?) )?counters? from  ?among (.+)", m -> with("Remova " + counters(m.group(1), m.group(2)) + " de ", bare(m.group(3)), ""));
        part("Remove (" + COUNT + ") (?:(.+?) )?counters? from (.+)", m -> with("Remova " + counters(m.group(1), m.group(2)) + " de ", thing(m.group(3).trim()), ""));
        part("Remove (all|any number of|one or more) ?(.+?)? counters from (.+)", m -> with("Remova " + switch (m.group(1)) {
            case "all" -> "todos os";
            case "one or more" -> "um ou mais";
            default -> "qualquer número de";
        } + " marcadores" + kind(m.group(2)) + " de ", thing(m.group(3).trim()), ""));
        part("Return (.+?) to (?:its|their) owner's hand", m -> with("Devolva ", thing(m.group(1)), " para a mão do dono"));
        part("Reveal your hand", m -> "Revele sua mão");
        part("Reveal the chosen creature type", m -> "Revele o tipo de criatura escolhido");
        part("Reveal the player you chose", m -> "Revele o jogador que você escolheu");
        part("Reveal (.+?) from your (?:hand|mão)(?: or choose (.+))?", m -> with("Revele ", thing(m.group(1)),
                m.group(2) == null ? " da sua mão" : with(" da sua mão ou escolha ", thing(m.group(2)), "")));
        part("(You may sacrifice|Sacrifice) any number of (.+)", m -> with((m.group(1).startsWith("You") ? "Você pode sacrificar" : "Sacrifique") + " qualquer número de ", bare(m.group(2)), ""));
        part("Sacrifice (.+)", m -> with("Sacrifique ", thing(m.group(1)), ""));
        part("(Tap|Untap) (.+)", m -> with("Tap".equals(m.group(1)) ? "Vire " : "Desvire ", tapped(m.group(2)), ""));
        part("Unattach (.+)", m -> "Desanexe " + m.group(1));
    }

    private static void part(final String english, final Function<MatchResult, String> translated) {
        PARTS.put(Pattern.compile(english), translated);
    }

    /** The cost in Portuguese. Null when a part of it is unknown. */
    static String translate(final String text) {
        final String whole = one(text);
        if (whole != null || !text.contains(", ")) {
            return whole;
        }
        final StringBuilder out = new StringBuilder();
        for (final String one : text.split(", (?:and )?(?=[A-Z{])")) {
            final String translated = one(one);
            if (translated == null) {
                return null;
            }
            out.append(out.isEmpty() ? translated : ", " + translated.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + translated.substring(1));
        }
        return out.toString();
    }

    private static String one(final String text) {
        if (MANA.matcher(text).matches()) {
            return text;
        }
        final String known = PortugueseRules.cost(text);
        if (known != null) {
            return known;
        }
        for (final Map.Entry<Pattern, Function<MatchResult, String>> part : PARTS.entrySet()) {
            final Matcher m = part.getKey().matcher(text);
            if (m.matches()) {
                final String translated = part.getValue().apply(m.toMatchResult());
                if (translated != null) {
                    return translated;
                }
            }
        }
        return null;
    }

    private static String with(final String before, final String what, final String after) {
        return what == null || after == null ? null : before + what + after;
    }

    private static String from(final String verb, final String what, final String where) {
        return from(verb, what, where, "");
    }

    private static String from(final String verb, final String what, final String where, final String after) {
        return with(verb, thing(what), with(" ", place(where), after));
    }

    private static String place(final String where) {
        return switch (where.toLowerCase(java.util.Locale.ROOT)) {
            case "your graveyard" -> "do seu cemitério";
            case "your hand", "your mão" -> "da sua mão";
            case "your library" -> "do seu grimório";
            case "a graveyard" -> "de um cemitério";
            case "the same graveyard" -> "de um mesmo cemitério";
            case "stack" -> "da pilha";
            case "exile" -> "do exílio";
            case "that player's graveyard" -> "do cemitério daquele jogador";
            case "their owner's library" -> "do grimório do dono";
            default -> null;
        };
    }

    private static String life(final String number) {
        return "1".equals(number) ? "1 ponto de vida" : number + " pontos de vida";
    }

    private static String counted(final String number, final String one, final String many) {
        final boolean single = number.matches("an?|one|1");
        return single ? "um " + one : PortugueseEffects.number(number, false) + " " + many;
    }

    private static String kind(final String counter) {
        return counter == null || counter.isBlank() ? "" : " " + PortugueseEffects.counter(counter.trim());
    }

    private static String counters(final String number, final String counter) {
        return counted(number, "marcador", "marcadores") + kind(counter);
    }

    private static String tapped(final String text) {
        final String said = text.trim().replaceAll(" {2,}", " ").replace("untapped untapped", "untapped").replace("untapped another", "untapped").replace("untapped other", "untapped")
                .replace("you controls you control", "you control");
        final Matcher any = Pattern.compile("any number of (.+)").matcher(said);
        return any.matches() ? with("qualquer número de ", bare(any.group(1)), "") : thing(said);
    }

    /** Several of a kind, without saying how many. */
    private static String bare(final String text) {
        final String many = thing("two " + text);
        return many == null ? null : many.replaceFirst("^(?:dois|duas) ", "");
    }

    private static String thing(final String text) {
        if (text.matches("CARDNAME|NICKNAME|ORIGINALHOST|all cards")) {
            return "all cards".equals(text) ? "todos os cards" : text;
        }
        final Matcher one = Pattern.compile("(?:an? )?((?:this|that) \\w+)").matcher(text);
        if (one.matches()) {
            final String described = PortugueseTargets.describe(one.group(1));
            return described.equals(one.group(1)) ? null : described;
        }
        final Matcher kinds = Pattern.compile("((?:" + COUNT + "|another) )(.*) or an? (.*)").matcher(text);
        if (kinds.matches()) {
            return with("", thing(kinds.group(1) + kinds.group(2)), with(" ou ", thing("a " + kinds.group(3)), ""));
        }
        String said = DOUBLED.matcher(unscripted(text)).replaceAll("$1").replaceFirst("^an other ", "another ").replace("two two ", "two ").replaceFirst("\\bany number of card$", "any number of cards")
                .replace("Elfs", "Elves").replace("Dwarfs", "Dwarves").replace("a targeted ", "target ");
        final Matcher m = COUNTED.matcher(said);
        final boolean many = m.matches() && !m.group(1).matches("an?|one|1");
        if (many && !said.matches(".*(?:s|and/or .*)\\b.*")) {
            said += "s";
        }
        final String chosen = PortugueseTargets.chosen(said);
        if (chosen != null) {
            return chosen;
        }
        // A number that is not asked for elsewhere
        final String counted = many ? PortugueseTargets.chosen(said.replaceFirst("^\\S+", "two")) : null;
        if (counted != null) {
            return PortugueseEffects.number(m.group(1), counted.startsWith("duas")) + counted.substring(counted.indexOf(' '));
        }
        // A card's own name, or a name that is not a type
        return m.matches() && m.group(2).matches("\\p{Lu}[\\p{L}']+(?: (?:of |the )?\\p{Lu}[\\p{L}']+)+") ? (many ? m.group(1) + " " : "um ") + m.group(2) : text.matches("\\p{Lu}.*") ? text : null;
    }

    /** A kind as the card's script writes it, which the engine puts in the text when it has no words for it: "a Card.Black+Other card" is another black card. */
    private static String unscripted(final String text) {
        final Matcher m = Pattern.compile("(" + COUNT + ") ([A-Z]\\w+)(?:;([A-Z]\\w+))?(?:\\.([^ ]+))?(.*?)((?: cards?)?)").matcher(text);
        if (!m.matches() || m.group(3) == null && m.group(4) == null) {
            return text;
        }
        final boolean other = m.group(4) != null && m.group(4).contains("Other");
        final StringBuilder kinds = new StringBuilder();
        for (final String word : m.group(4) == null ? new String[0] : m.group(4).split("\\+")) {
            if (!word.matches("Other|YouCtrl|Self|Triggered.*|cmc.*|with.*|named.*|.*Graveyard.*")) {
                kinds.append(word.replaceFirst("^!", "non").replace("faceDown", "face-down").toLowerCase(java.util.Locale.ROOT)).append(' ');
            }
        }
        final String noun = ("Card".equals(m.group(2)) ? "card" : m.group(2).toLowerCase(java.util.Locale.ROOT)) + (m.group(3) == null ? "" : " or " + m.group(3).toLowerCase(java.util.Locale.ROOT));
        final boolean named = m.group(4) != null && m.group(4).contains("named");
        final String count = other && m.group(1).matches("an?") ? "another" : m.group(1) + (other ? " other" : "");
        return count + " " + kinds + noun + ("Card".equals(m.group(2)) ? m.group(6).replaceFirst("^ card", "") : m.group(6))
                + (named ? " named " + m.group(4).replaceFirst(".*named", "") + m.group(5) : m.group(5));
    }
}
