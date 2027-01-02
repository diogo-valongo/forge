package forge.util.lang;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The notes that the game writes under a card's rules: its damage, what was chosen for it and what it is attached to. Each is a label and
 * what goes with it, which may be a name, a colour, a type or a number.
 */
final class PortugueseNotes {
    private PortugueseNotes() {
    }

    private static final Map<Pattern, String> NOTES = new LinkedHashMap<>();

    static {
        final String[] list = {
            "Token( card)?=Ficha", "Emblem=Emblema", "Boon=Dádiva", "Effect=Efeito",
            "(.+) counters: (-?\\d+)=Marcadores #1: $2", "Damage: (\\d+)=Dano: $1", "Assigned Damage: (\\d+)=Dano atribuído: $1", "Regeneration Shields: (\\d+)=Escudos de regeneração: $1",
            "Phased Out=Fora de fase", "\\^Exerted\\^=^Exaurido^", "\\^Detained\\^=^Detido^",
            "Text changed: all instances of color words are replaced by (.+?)\\.=Texto alterado: todas as palavras de cor foram trocadas por @1.",
            "Text changed: all instances of basic land types are replaced by (.+?)\\.=Texto alterado: todos os tipos de terreno básico foram trocados por @1.",
            "Text changed: all instances of creature types are replaced by (.+?)\\.=Texto alterado: todos os tipos de criatura foram trocados por @1.",
            "Text changed: all instances of (.+?) are replaced by (.+?)\\.=Texto alterado: @1 foi trocado por @2 em todo o texto.",
            "Intensity: (.+)=Intensidade: $1", "Prevent the next (\\d+) damage that would be dealt to (.+) this turn\\.=Previne o próximo dano que seria causado a $2 neste turno (até $1).",
            "Draft Notes: (.+)=Anotações do draft: $1", "\\(chosen type: (.+), (.+)\\)=(tipos escolhidos: @1, @2)", "\\(chosen type: (.+)\\)=(tipo escolhido: @1)",
            "\\(noted types?: (.+)\\)=(tipos anotados: @1)", "\\(chosen card: (.+)\\)=(card escolhido: $1)", "\\(chosen cards: (.+)\\)=(cards escolhidos: $1)",
            "\\(chosen number: (.+)\\)=(número escolhido: $1)", "\\(stored dice results: (.+)\\)=(resultados de dados guardados: $1)", "\\(chosen player: (.+)\\)=(jogador escolhido: $1)",
            "\\(chosen mode: (.+)\\)=(modo escolhido: @1)", "\\(named cards?: Hidden\\)=(card nomeado: oculto)", "\\(named card: (.+)\\)=(card nomeado: $1)", "\\(named cards: (.+)\\)=(cards nomeados: $1)",
            "\\(In room: (.+)\\)=(Na sala: @1)", "\\(Class Level: (.+)\\)=(Nível da Classe: $1)", "\\(Ring Level: (.+)\\)=(Nível do Anel: $1)", "Sector: (.+)=Setor: @1",
            "=Attached: (.+)===Anexados: $1=", "\\*Attached to (.+)\\*=*Anexado a $1*", "\\*Enchanting (.+)\\*=*Encantando $1*", "\\+Controlling: (.+)\\+=+Controlando: $1+",
            "Sprocket: (.+)=Engrenagem: $1", "Protected by: (.+)=Protegida por: $1", "\\^Cloned via: (.+)\\^=^Clonado por: $1^", "Cloned by: (.+)=Clonado por: $1", "Imprinting: (.+)=Gravados: $1",
            "Exiled until this leaves the battlefield: (.+)=Exilados até isto deixar o campo de batalha: $1", "Exiled: (.+)=Exilados: $1", "Haunted by: (.+)=Assombrada por: $1", "Haunting (.+)=Assombrando $1",
            "Encoded: (.+)=Cifrados: $1", "Must block (.+)=Deve bloquear $1", "Current Card Colors: (.+)=Cores atuais: @1", "Current Storm Count: (.+)=Mágicas conjuradas neste turno: $1", "Owner: (.+)=Dono: $1",
            "Lights: (.+)=Luzes: $1", "\\[Chosen direction: (.+)\\]=[Direção escolhida: @1]", "\\[Chosen value: (.+)\\]=[Valor escolhido: @1]", "Paired With: (.+)=Em par com: $1", "Merged Cards: (.+)=Cards mesclados: $1",
            "Non ability features:=Outras características:", "(.+) can block any number of creatures\\.=$1 pode bloquear qualquer número de criaturas.",
            "(.+) can block an additional creature each combat\\.=$1 pode bloquear uma criatura adicional a cada combate.",
            "(.+) can block an additional (.+) creatures each combat\\.=$1 pode bloquear criaturas adicionais a cada combate (@2).",
            "(.+) can't have or gain (.+)\\.=$1 não pode ter nem ganhar %2.", "(.+)'s (Partner )?Commander=Comandante de $1",
        };
        for (final String entry : list) {
            final int at = entry.startsWith("=") ? entry.indexOf("==") + 1 : entry.indexOf('=');
            NOTES.put(Pattern.compile(entry.substring(0, at)), entry.substring(at + 1));
        }
    }

    private static final Map<String, String> WORDS = Map.ofEntries(Map.entry("white", "branco"), Map.entry("blue", "azul"), Map.entry("black", "preto"), Map.entry("red", "vermelho"),
            Map.entry("green", "verde"), Map.entry("colorless", "incolor"), Map.entry("left", "esquerda"), Map.entry("right", "direita"), Map.entry("odd", "ímpar"), Map.entry("even", "par"),
            Map.entry("alpha", "Alfa"), Map.entry("beta", "Beta"), Map.entry("gamma", "Gama"), Map.entry("instant", "mágica instantânea"), Map.entry("sorcery", "feitiço"),
            Map.entry("planeswalker", "planeswalker"), Map.entry("battle", "batalha"));
    private static final Pattern PART = Pattern.compile("([$@#%])(\\d)");

    /** The note in Portuguese, or the line itself when it is not one. */
    static String translate(final String line) {
        for (final Map.Entry<Pattern, String> note : NOTES.entrySet()) {
            final Matcher m = note.getKey().matcher(line);
            if (m.matches()) {
                final Matcher part = PART.matcher(note.getValue());
                final StringBuilder out = new StringBuilder();
                int from = 0;
                while (part.find()) {
                    final String said = m.group(Integer.parseInt(part.group(2)));
                    out.append(note.getValue(), from, part.start()).append(switch (part.group(1)) {
                        case "@" -> words(said);
                        case "#" -> PortugueseEffects.counter(said);
                        case "%" -> String.valueOf(PortugueseEffects.keyword(said));
                        default -> said;
                    });
                    from = part.end();
                }
                return out.append(note.getValue().substring(from)).toString();
            }
        }
        return line;
    }

    /** Colours and types, one or more. Any other word stays as it is. */
    private static String words(final String said) {
        final StringBuilder out = new StringBuilder();
        for (final String word : said.split("(?<=[ ,])|(?=[ ,])")) {
            final String known = WORDS.get(word.toLowerCase(Locale.ROOT));
            final String type = known != null ? known : "and".equals(word) ? "e" : PortugueseTargets.type(word);
            out.append(type == null ? word : type);
        }
        return out.toString();
    }
}
