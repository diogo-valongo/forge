package forge.util.lang;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import forge.util.TextTranslation;

/**
 * Translates to Portuguese the sentences that the engine puts together to say what a spell or ability does ("Ana draws two cards."). They are
 * shown on the stack and in the game log. Every effect builds its own, from few parts, so the parts are translated. A sentence with an unknown
 * part is left as it is.
 */
final class PortugueseEffects {

    private PortugueseEffects() {
    }

    /** Who does something, and whether the verb that follows is in the plural. */
    private record Who(String text, boolean many) {
    }

    /** One form of sentence. The function gives null when a part is unknown, and the next form is tried. */
    private record Form(Pattern english, Function<Matcher, String> portuguese) {
    }

    private static final List<Form> FORMS = new ArrayList<>();
    private static final Map<String, String> SENTENCES = new HashMap<>();
    private static final Map<String, Who> PEOPLE = new HashMap<>();
    private static final Map<String, String> OBJECTS = new HashMap<>();
    private static final Map<String, String> KEYWORDS = new HashMap<>();
    private static final Map<String, String> COUNTERS = new HashMap<>();
    private static final Map<String, String> TIMES = new LinkedHashMap<>();
    private static final Map<String, String> PLACES = new LinkedHashMap<>();
    private static final Map<String, String> NUMBERS = new HashMap<>();

    private static final String NUMBER = "(?:an?|\\d+|X|zero|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|thirteen|fourteen|fifteen|sixteen"
            + "|seventeen|eighteen|nineteen|twenty|that many|any number of)";
    /** "their library", or the name of its owner before it. The name is already written the Portuguese way ("de Ana"). */
    private static final String OF = "(?:their|his or her|your|the|(.+?)'s|de (.+?)) ";
    private static final String STAT = "[+-]?[\\dX]+/[+-]?[\\dX]+";

    /** Where a sentence ends and the next one begins. */
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!])\\s+(?=[\\p{Lu}(\"])|\\s*\\n\\s*");
    /** An English word in a text that should be a name. */
    private static final Pattern ENGLISH = Pattern.compile("\\b(?:target|targets|each|all|creatures?|players?|opponents?|the|that|this|those|these|cards?|you|your|other|another|any"
            + "|with|from|if|when|whenever|its|it|their|they|lands?|permanents?|spells?|tokens?|controls?|may|until|then|for|nothing)\\b", Pattern.CASE_INSENSITIVE);
    /** Small words that no player's name is likely to have. */
    private static final Pattern NOT_NAME = Pattern.compile("(?<![\\p{L}\\d])(?:an?|on|at|in|of|to|by|among|end|times|counters?|stickers?|zero|one|two|three|four|five|six|unless|this|damage)(?![\\p{L}\\d])");
    /** "Lightning Bolt (32)". A card's name does not start with a small letter. */
    private static final Pattern CARD_NAME = Pattern.compile("[^\\p{Ll}\\s(,\\[][^()]*(?:\\([^()\\d][^()]*\\)[^()]*)?\\(\\d+\\)");
    /** Where the engine leaves a blank, for it does not know the card or player yet. */
    private static final Pattern BLANK = Pattern.compile("(?<=\\b(?:Each|counters? from .{1,60} to|[Pp]uts?|[Rr]eturns?|[Ee]xiles?|on|of|from|among|[Cc]ounter|[Tt]ap|[Uu]ntap|[Cc]opy|play|plays|cast|casts|[Ss]acrifices?|[Tt]ransform|[Aa]irbend|dealt to|damage to|shuffle|Shuffle)) (?=[ .,]|$)");
    private static final Pattern DIVIDED = Pattern.compile("(damage divided (?:[\\w() ]+ )?(?:to|among)) *\\n");
    private static final String UNKNOWN = "@@";
    private static final Pattern NAMED = Pattern.compile("(?:.*\\(\\d+\\)|CARDNAME|NICKNAME|ORIGINALHOST)(?:'s ability)?");
    private static final Pattern ABILITY_WORD = Pattern.compile("^\\p{Lu}[^.—()]{2,30} — ");
    private static final Pattern REMINDED = Pattern.compile("(?s)(\\s*)(\\p{Lu}[^().]*?)\\.? \\((?=\\p{Lu}).*\\)\\.?(\\s*)");
    private static final Pattern TOLD = Pattern.compile("(\\[[^\\]]+\\] )(\\p{Lu}.+)");
    private static final Pattern NAMED_CARD = Pattern.compile("(?:up to )?(" + NUMBER + "|any number of) cards? (not )?named (.+)");
    private static final Pattern EVERY = Pattern.compile("(each|all)( other)? (.+)");
    private static final Pattern REMINDER = Pattern.compile("\\([^()]*(?:\\([^()]*\\)[^()]*)*\\)\\.?");

    static {
        map(NUMBERS, "a=um|an=um|one=um|two=dois|three=três|four=quatro|five=cinco|six=seis|seven=sete|eight=oito|nine=nove|ten=dez|eleven=onze|twelve=doze|thirteen=treze"
                + "|fourteen=catorze|fifteen=quinze|sixteen=dezesseis|seventeen=dezessete|eighteen=dezoito|nineteen=dezenove|twenty=vinte");
        map(KEYWORDS, "hexproof chosencolor=resistência a magia contra a cor escolhida|landwalk chosentype=travessia de terreno do tipo escolhido|protection from chosenplayername=proteção contra o jogador escolhido|protection from that player=proteção contra aquele jogador|protection=proteção|protection:player.opponent:each of your opponents=proteção contra cada um de seus oponentes|flying=voar|first strike=iniciativa|double strike=golpe duplo|deathtouch=toque mortífero|vigilance=vigilância|trample=atropelar|lifelink=vínculo com a vida"
                + "|haste=ímpeto|reach=alcance|menace=ameaçar|hexproof=resistência a magia|indestructible=indestrutível|shroud=manto|defender=defensor|flash=lampejo|prowess=destreza"
                + "|fear=amedrontar|intimidate=intimidar|shadow=sombra|wither=murchar|infect=infectar|banding=formar bandos|horsemanship=equitação|skulk=esquivo|persist=persistir"
                + "|undying=imortal|prismatic=prismático|flanking=flanquear|exalted=exaltado|changeling=morfoloide|cascade=cascata|myriad=miríade|melee=embate|mentor=mentor"
                + "|battle cry=grito de guerra|double team=dupla equipe|hexproof black=resistência a magia contra preto|hexproof blue=resistência a magia contra azul|decayed=decomposto|provoke=provocar|riot=tumulto|training=treinamento|phasing=sair de fase|storm=rajada|rebound=rebote|convoke=convocar|flashback=recapitular"
                + "|islandwalk=travessia de ilhas|swampwalk=travessia de pântanos|mountainwalk=travessia de montanhas|forestwalk=travessia de florestas|plainswalk=travessia de planícies"
                + "|protection from everything=proteção contra tudo|protection from white=proteção contra branco|protection from blue=proteção contra azul"
                + "|protection from each color=proteção contra cada cor|protection from black=proteção contra preto|protection from red=proteção contra vermelho|protection from green=proteção contra verde"
                + "|protection from the chosen color=proteção contra a cor escolhida|protection from colorless=proteção contra incolor|protection from artifacts=proteção contra artefatos|protection from creatures=proteção contra criaturas");
        map(COUNTERS, "charge=de carga|time=de tempo|energy=de energia|stun=de atordoamento|quest=de missão|loyalty=de lealdade|poison=de veneno|oil=de óleo|spore=de esporo|fade=de desvanecer"
                + "|ticket=de bilhete|storage=de armazenamento|experience=de experiência|finality=de finalidade|depletion=de esgotamento|verse=de verso|lore=de saber|plan=de plano"
                + "|shield=de escudo|doom=de destruição|ice=de gelo|tide=de maré|soul=de alma|fate=de destino|flood=de inundação|page=de página|fuse=de pavio|bounty=de recompensa"
                + "|brick=de tijolo|plague=de praga|growth=de crescimento|corpse=de cadáver|blaze=de chama|hour=de hora|gold=de ouro|omen=de presságio|pressure=de pressão|blood=de sangue"
                + "|corruption=de corrupção|flame=de chama|book=de livro|burden=de fardo|luck=de sorte|devotion=de devoção|egg=de ovo|delay=de atraso|infection=de infecção|wind=de vento"
                + "|healing=de cura|study=de estudo|slime=de lodo|feather=de pena|divinity=de divindade|dream=de sonho|sleep=de sono|arrow=de flecha|death=de morte|blessing=de bênção"
                + "|age=de idade|rad=de radiação|defense=de defesa|level=de nível|hatchling=de filhote|ki=de ki|ingredient=de ingrediente|rust=de ferrugem|mine=de mina|ore=de minério"
                + "|invasion=de invasão|slumber=de sono|loot=de saque|fury=de fúria|unity=de união|collection=de coleção|velocity=de velocidade|fungus=de fungo|stash=de esconderijo");
        map(COUNTERS, "acorn=de bolota|acquired taste=de gosto adquirido|aegis=de égide|aim=de mira|arrowhead=de ponta de flecha|awakening=de despertar|bait=de isca|blight=de praga|bloodline=de linhagem"
                + "|bloodstain=de mancha de sangue|bore=de perfuração|brain=de cérebro|bribery=de suborno|cage=de gaiola|carrion=de carniça|chorus=de coro|coin=de moeda|component=de componente"
                + "|conqueror=de conquistador|contested=de disputa|croak=de coaxo|credit=de crédito|crystal=de cristal|cube=de cubo|currency=de moeda|descent=de descida|despair=de desespero"
                + "|discovery=de descoberta|duty=de dever|echo=de eco|elixir=de elixir|ember=de brasa|eon=de éon|eruption=de erupção|exposure=de exposição|eyeball=de globo ocular"
                + "|eyestalk=de pedúnculo ocular|everything=de tudo|feeding=de alimentação|fellowship=de sociedade|fetch=de busca|filibuster=de obstrução|film=de filme|fire=de fogo|flavor=de sabor"
                + "|foreshadow=de prenúncio|funk=de funk|gem=de gema|ghostform=de forma fantasmagórica|glass=de vidro|glyph=de glifo|harmony=de harmonia|hatching=de eclosão|hit=de acerto"
                + "|hone=de afiação|hope=de esperança|hoofprint=de pegada|hourglass=de ampulheta|hunger=de fome|husk=de casca|impostor=de impostor|incarnation=de encarnação|incubation=de incubação"
                + "|influence=de influência|ingenuity=de engenhosidade|intel=de informação|intervention=de intervenção|invitation=de convite|isolation=de isolamento|javelin=de dardo|judgment=de julgamento|kick=de chute"
                + "|knowledge=de conhecimento|landmark=de marco|manabond=de vínculo de mana|magnet=de ímã|mana=de mana|manifestation=de manifestação|mannequin=de manequim|matrix=de matriz|memory=de memória"
                + "|midway=de parque de diversões|mining=de mineração|mire=de lamaçal|music=de música|muster=de reunião|necrodermis=de necroderme|net=de rede|nest=de ninho|odor=de odor"
                + "|pain=de dor|palliation=de alívio|paralyzation=de paralisia|peace=de paz|petal=de pétala|petrification=de petrificação|pin=de alfinete|plot=de trama|phylactery=de filactério"
                + "|phyresis=de phyrese|point=de ponto|polyp=de pólipo|possession=de possessão|prey=de presa|promotion=de promoção|pupa=de pupa|rally=de mobilização|refine=de refinamento"
                + "|rejection=de rejeição|release=de libertação|reprieve=de indulto|rev=de rotação|revival=de renascimento|ribbon=de fita|ritual=de ritual|rope=de corda|saurian=de sáurio"
                + "|scream=de grito|scroll=de pergaminho|shell=de concha|shred=de fragmento|shy=de timidez|sin=de pecado|silver=de prata|skewer=de espeto|sleight=de prestidigitação"
                + "|soot=de fuligem|spite=de rancor|story=de história|strife=de conflito|supply=de suprimento|takeover=de tomada|task=de tarefa|theft=de roubo|tower=de torre"
                + "|trap=de armadilha|treasure=de tesouro|unlock=de destrancamento|valor=de bravura|vitality=de vitalidade|vortex=de vórtice|voyage=de viagem|wage=de salário|winch=de guincho"
                + "|wish=de desejo|wreck=de destroço|contract=de contrato");
        for (final String entry : ("he=ele|she=ela|that player=aquele jogador|each player=cada jogador|each opponent=cada oponente|each other player=cada outro jogador|the chosen player=o jogador escolhido"
                + "|target player=o jogador alvo|target opponent=o oponente alvo|an opponent=um oponente|a player=um jogador|you=você|they=ele|it=ela|its controller=o controlador dela"
                + "|its owner=o dono dela|that creature=aquela criatura|this creature=esta criatura|that card=aquele card|that permanent=aquela permanente|enchanted creature=a criatura encantada"
                + "|equipped creature=a criatura equipada|defending player=o jogador defensor|this permanent=esta permanente|this artifact=este artefato|this land=este terreno"
                + "|this enchantment=este encantamento|that land=aquele terreno|the token=a ficha|that token=aquela ficha|this token=esta ficha|the creature=a criatura").split("\\|")) {
            final String[] sides = entry.split("=");
            PEOPLE.put(sides[0], new Who(sides[1], false));
        }
        for (final String entry : ("all creatures=todas as criaturas|creatures you control=as criaturas que você controla|other creatures you control=as outras criaturas que você controla"
                + "|attacking creatures=as criaturas atacantes|attacking creatures you control=as criaturas atacantes que você controla|blocking creatures=as criaturas bloqueadoras"
                + "|creatures your opponents control=as criaturas que seus oponentes controlam|creatures an opponent controls=as criaturas que um oponente controla|permanents you control=as permanentes que você controla"
                + "|creatures without flying=as criaturas sem voar|those creatures=aquelas criaturas|each player and each opponent=todos os jogadores|valid card=as cartas afetadas"
                + "|artifacts you control=os artefatos que você controla|lands you control=os terrenos que você controla|creature tokens you control=as fichas de criatura que você controla").split("\\|")) {
            final String[] sides = entry.split("=");
            PEOPLE.put(sides[0], new Who(sides[1], true));
        }
        map(OBJECTS, "it=a|them=os|itself=si mesma|that card=aquele card|that creature=aquela criatura|those cards=aqueles cards|that permanent=aquela permanente|this creature=esta criatura"
                + "|this artifact=este artefato|this land=este terreno|this enchantment=este encantamento|this permanent=esta permanente|enchanted creature=a criatura encantada|equipped creature=a criatura equipada"
                + "|exiled card=o card exilado|the exiled card=o card exilado|exiled cards=os cards exilados|exiled permanent=a permanente exilada|blocked creature=a criatura bloqueada"
                + "|blocking creature=a criatura bloqueadora|damaged creature=a criatura que sofreu dano|those creatures=aquelas criaturas|that land=aquele terreno|the token=a ficha|that token=aquela ficha"
                + "|all creatures=todas as criaturas|all other creatures=todas as outras criaturas|all artifacts=todos os artefatos|all enchantments=todos os encantamentos|all lands=todos os terrenos"
                + "|all permanents=todas as permanentes|all nonland permanents=todas as permanentes que não sejam terrenos|all artifacts and enchantments=todos os artefatos e encantamentos"
                + "|all auras=todas as Auras|all equipment cards=todos os Equipamentos|all tapped creatures=todas as criaturas viradas|all cards=todos os cards|all planeswalkers=todos os planeswalkers"
                + "|all creatures an opponent controls=todas as criaturas que um oponente controla|all creatures you don't control=todas as criaturas que você não controla"
                + "|all creatures you control=todas as criaturas que você controla|all graveyards=todos os cemitérios|each creature=cada criatura|each other creature=cada outra criatura"
                + "|each player=cada jogador|each opponent=cada oponente|each creature and each player=cada criatura e cada jogador|each creature without flying=cada criatura sem voar"
                + "|each creature with flying=cada criatura com voar|each creature or planeswalker=cada criatura ou planeswalker|each creature and planeswalker=cada criatura e planeswalker|each planeswalker=cada planeswalker"
                + "|each creature that player controls=cada criatura que aquele jogador controla|each creature an opponent controls=cada criatura que um oponente controla"
                + "|each creature you control=cada criatura que você controla|each other creature you control=cada outra criatura que você controla|each creature you don't control=cada criatura que você não controla"
                + "|each attacking creature=cada criatura atacante|each valid permanent=cada permanente afetada|all valid cards=todos os cards afetados|something=algo|(nothing)=nada|a target card or player=um card ou jogador alvo"
                + "|each creature and each opponent=cada criatura e cada oponente|a permanent=uma permanente|any target=qualquer alvo");
        map(TIMES, " until your next upkeep= até sua próxima manutenção| until end of combat= até o final do combate| until end of turn= até o final do turno| until your next turn= até seu próximo turno| until the end of your next turn= até o final do seu próximo turno"
                + "| until your next end step= até sua próxima etapa final| this turn= neste turno| this combat= neste combate"
                + "| at the beginning of the next end step= no início da próxima etapa final| at the beginning of your next end step= no início da sua próxima etapa final"
                + "| at the beginning of the next cleanup step= no início da próxima etapa de limpeza| at the beginning of your next upkeep= no início da sua próxima manutenção"
                + "| at the beginning of the next turn's upkeep= no início da manutenção do próximo turno| at end of combat= no final do combate| perpetually= perpetuamente");
        map(PLACES, " from the graveyard= do cemitério| from your graveyard= do seu cemitério| from their graveyard= do cemitério| from exile= do exílio| from their hand= da mão| from the hand= da mão| from your hand= da sua mão| from their library= do grimório"
                + "| from the battlefield= do campo de batalha| from their all=| from their graveyard or their exile= do cemitério ou do exílio| from their hand or their graveyard= da mão ou do cemitério| into their battlefield= no campo de batalha| into their exile= no exílio| onto the battlefield under their control= no campo de batalha sob seu controle| with an additional +1/+1 counter on it= com um marcador +1/+1 adicional| to its owner's hand= para a mão do dono| to the library= para o grimório| into their library= no grimório| into the command zone= na zona de comando| on top of their library in a random order= no topo do grimório em ordem aleatória| with a +1/+1 counter on it= com um marcador +1/+1| on the top or bottom of their library= no topo ou no fundo do grimório| from the top of its owner's library= a partir do topo do grimório do dono| to its owner's hand= para a mão do dono| to their owner's hand= para a mão do dono| to their owners' hands= para a mão dos donos| into its owner's hand= na mão do dono"
                + "| in its owner's hand= na mão do dono| to your hand= para sua mão| to their hand= para a mão| into your hand= na sua mão| into their hand= na mão"
                + "| to the battlefield tapped and attacking= ao campo de batalha, virado e atacando| to the battlefield tapped= ao campo de batalha, virado| to the battlefield= ao campo de batalha"
                + "| onto the battlefield tapped and attacking= no campo de batalha, virado e atacando| onto the battlefield tapped= no campo de batalha, virado| onto the battlefield= no campo de batalha"
                + "| into their owner's hand= na mão do dono| into their owner's graveyard= no cemitério do dono| into its owner's graveyard= no cemitério do dono| into their graveyard= no cemitério| into your graveyard= no seu cemitério| into its owner's library= no grimório do dono| into their owner's library= no grimório do dono"
                + "| on top of its owner's library= no topo do grimório do dono| on the bottom of its owner's library= no fundo do grimório do dono| on top of their library in any order= no topo do grimório em qualquer ordem"
                + "| on the bottom of their library in a random order= no fundo do grimório em ordem aleatória| on the bottom of their library in any order= no fundo do grimório em qualquer ordem"
                + "| on top of their library= no topo do grimório| on the bottom of their library= no fundo do grimório| on top of your library= no topo do seu grimório| on the bottom of your library= no fundo do seu grimório"
                + "| under your control= sob seu controle| under its owner's control= sob o controle do dono| under their owner's control= sob o controle do dono| under their owners' control= sob o controle dos donos| under their control= sob seu controle"
                + "| face down= com a face para baixo| tapped= virado");
        map(SENTENCES, "Targeting:=Alvos:|Investigate.=Investigue.|Proliferate.=Prolifere.|Populate.=Povoe.|Learn.=Aprenda.|Time travel.=Viaje no tempo.|It becomes day.=Torna-se dia.|It becomes night.=Torna-se noite."
                + "|It can't be regenerated.=Ela não pode ser regenerada.|They can't be regenerated.=Elas não podem ser regeneradas.|Roll to Visit Your Attractions.=Role o dado para visitar suas Atrações."
                + "|Repeat something. Somebody should really write a better StackDescription!=Repete o efeito.|Repeat something.=Repete o efeito.|Somebody should really write a better StackDescription!="
                + "|Please improve the stack description.=|Put that card and exile all other cards revealed this way.=Exila todos os outros cards revelados desta forma."
                + "|Activate only as a sorcery.=Ative somente como um feitiço.|P discards those cards.=Esses cards são descartados.|You may choose new targets for the copy.=Você pode escolher novos alvos para a cópia."
                + "|You may choose new targets for the copies.=Você pode escolher novos alvos para as cópias.|Each player shuffles their hand and graveyard into their library, then draws seven cards.=Cada jogador embaralha a mão e o cemitério no grimório e depois compra sete cards."
                + "|Error - no target players for RevealHand.=|End the turn.=Termine o turno.|The game is a draw.=O jogo termina empatado.|Then shuffle.=Depois, embaralhe.|Repeat this process.=Repita este processo.");
        forms();
    }

    private static void map(final Map<String, String> into, final String list) {
        for (final String entry : list.split("\\|")) {
            final int equals = entry.indexOf('=');
            into.put(entry.substring(0, equals), entry.substring(equals + 1));
        }
    }

    private static void form(final String english, final Function<Matcher, String> portuguese) {
        FORMS.add(new Form(Pattern.compile(english), portuguese));
    }

    /** A sentence about what someone does: its first group is who, and the verb is given in both numbers. */
    private static void does(final String verb, final String one, final String many, final String rest, final Function<Matcher, String> translated) {
        form("(.*?)(?: each)? ?(?<!\\w)(may )?(?:" + verb + ")" + rest, m -> {
            final Who who = m.group(1).isBlank() ? new Who("", false) : who(m.group(1));
            final String object = translated.apply(m);
            if (who == null || object == null) {
                return null;
            }
            final boolean may = m.group(2) != null;
            final String said = may ? INFINITIVE_STEPS.entrySet().stream().reduce(object, (text, e) -> text.replace(e.getKey(), e.getValue()), (a, b) -> a) : object;
            return (who.text + " " + (may ? (who.many ? "podem " : "pode ") + infinitive(one) : who.many ? many : one) + said).trim();
        });
    }

    private static final Map<String, String> INFINITIVES = new HashMap<>();

    static {
        map(INFINITIVES, "compra=comprar|tritura=triturar|descarta=descartar|sacrifica=sacrificar|conjura=conjurar|joga=jogar|exila=exilar|coloca=colocar|devolve=devolver|escolhe=escolher|revela=revelar|olha=olhar"
                + "|procura=procurar|ganha=ganhar|perde=perder|cria=criar|paga=pagar|embaralha=embaralhar|adiciona=adicionar|recebe=receber|remove=remover|distribui=distribuir|conjura uma=conjurar uma|ganha o controle de=ganhar o controle de");
    }

    /** What follows "pode procurar": the next steps are in the infinitive too. */
    private static final Map<String, String> INFINITIVE_STEPS = new LinkedHashMap<>();

    static {
        map(INFINITIVE_STEPS, ", revela-o=, revelá-l|, exila-o=, exilá-l|, coloca-o=, colocá-l| e depois embaralha= e depois embaralhar");
        INFINITIVE_STEPS.replaceAll((from, to) -> to.endsWith("-l") ? to + "o" : to);
    }

    private static String infinitive(final String verb) {
        return INFINITIVES.getOrDefault(verb, verb);
    }

    private static void forms() {
        // Cards and life
        does("draws?", "compra", "compram", " (" + NUMBER + ") +cards?", m -> " " + counted(m.group(3), "card", "cards", false));
        does("draws?", "compra", "compram", " (" + NUMBER + ") cards? for each (.+)", m -> with(each(m.group(4)), e -> " " + counted(m.group(3), "card", "cards", false) + " para cada " + e));
        does("mills?", "tritura", "trituram", " (" + NUMBER + ") +cards?", m -> " " + counted(m.group(3), "card", "cards", false));
        does("discards?", "descarta", "descartam", " (" + NUMBER + ") cards?( at random)?", m -> " " + counted(m.group(3), "card", "cards", false) + (m.group(4) == null ? "" : " ao acaso"));
        does("discards?", "descarta", "descartam", " (their hands?|that card|those cards|the rest|any number)", m -> " " + switch (m.group(3)) {
            case "that card" -> "aquele card";
            case "those cards" -> "aqueles cards";
            case "the rest" -> "o restante";
            case "any number" -> "qualquer número de cards";
            default -> "a mão";
        });
        does("discards?", "descarta", "descartam", " (.+)", m -> with(thing(m.group(3)), t -> " " + t));
        does("gains?", "ganha", "ganham", " (\\d+|X) life", m -> " " + life(m.group(3)));
        does("gains?", "ganha", "ganham", " (\\d+|X) life for each (.+)", m -> with(each(m.group(4)), e -> " " + life(m.group(3)) + " para cada " + e));
        does("loses?", "perde", "perdem", " (\\d+|X) life", m -> " " + life(m.group(3)));
        does("loses?", "perde", "perdem", " the game", m -> " o jogo");
        does("wins?", "vence", "vencem", " the game", m -> " o jogo");
        form("(.+?) (gains?|loses?) life equal to (.+)", m -> with(who(m.group(1)), w -> with(amount(m.group(3)), a -> w.text + (m.group(2).startsWith("gain") ? w.many ? " ganham" : " ganha"
                : w.many ? " perdem" : " perde") + " uma quantidade de vida igual " + a)));
        form("de (.+?) life total becomes (\\d+|X)", m -> "O total de vida de " + m.group(1) + " se torna " + m.group(2));
        does("scr(?:y|ies)", "usa", "usam", " \\(?(\\w+)\\)?", m -> " Vidência " + m.group(3));
        does("surveils?", "usa", "usam", " \\(?(\\w+)\\)?", m -> " Vigiar " + m.group(3));
        does("bolsters?", "usa", "usam", " (\\w+)", m -> " Revigorar " + m.group(3));
        does("discovers?", "usa", "usam", " (\\w+)", m -> " Descobrir " + m.group(3));
        does("adds?", "adiciona", "adicionam", " mana", m -> " mana");
        does("adds?", "adiciona", "adicionam", " ((?:\\{[^}]+\\})+)", m -> " " + m.group(3));
        does("adds?", "adiciona", "adicionam", " \\{\\}", m -> " mana");
        does("becomes?", "se torna", "se tornam", " the monarch", m -> " o monarca");
        does("takes?", "assume", "assumem", " the initiative", m -> " a dianteira");
        does("takes?", "tem", "têm", " an extra turn after this one", m -> " um turno extra depois deste");
        does("skips?", "pula", "pulam", " (?:his/her|their) next (\\d+) turn\\(?s?\\)?", m -> "1".equals(m.group(3)) ? " seu próximo turno" : " seus próximos " + m.group(3) + " turnos");
        does("prevents?", "previne", "previnem", " all combat damage this turn", m -> " todo o dano de combate neste turno");
        form("Prevent the next (\\d+|X) damage that would be dealt to (.+) this turn", m -> with(both(m.group(2)), t -> "Previna os próximos " + m.group(1) + " pontos de dano que " + t + " sofreria neste turno"));

        // Counters
        does("gets?", "recebe", "recebem", " (" + NUMBER + ") (\\S+) counters?", m -> " " + counters(m.group(3), m.group(4)));
        does("puts?", "coloca", "colocam", " an? ([\\w ]+,[\\w ,]+) counter on (.+)", m -> with(thing(m.group(4)), t -> " " + counters("a", m.group(3)) + " " + on(t)));
        form("(.+ puts? .+ counters? on .+) for each (.+)", m -> with(formed(m.group(1)), t -> with(each(m.group(2)), e -> t + " para cada " + e)));
        form("(.+) drafts? a card from (.+)'s spellbook", m -> with(who(m.group(1)), w -> w.text + (w.many ? " escolhem" : " escolhe") + " um card do grimório de mágicas de " + m.group(2)));
        form("(.+) votes? for (.+)", m -> with(who(m.group(1)), w -> with(voted(m.group(2)), t -> w.text + (w.many ? " votam em " : " vota em ") + t)));
        form("(.+?) +until end of turn", m -> with(names(m.group(1)), n -> n + ": efeito até o final do turno"));
        form("(.+ to the battlefield) with an additional (\\w+) counter on it", m -> with(formed(m.group(1)), t -> t + " com um marcador adicional " + counter(m.group(2))));
        form("X target creatures(?: with power (\\d+) or less)? \\[(.+)\\] (can't be blocked this turn|can't block this turn|gain protection from the chosen color until end of turn)", m -> with(names(m.group(2)), n -> "X criaturas alvo" + (m.group(1) == null ? "" : " com poder " + m.group(1) + " ou menos") + " [" + n + "] "
                + switch (m.group(3)) {
                    case "can't be blocked this turn" -> "não podem ser bloqueadas neste turno";
                    case "can't block this turn" -> "não podem bloquear neste turno";
                    default -> "ganham proteção contra a cor escolhida até o final do turno";
                }));
        does("puts?", "coloca", "colocam", " (?:(up to )?(" + NUMBER + ") )((?:first|double) strike|\\S+) counters? on (.+)", m -> with(thing(m.group(6)), t -> " " + (m.group(3) == null ? "" : "até ") + counters(m.group(4), m.group(5)) + " " + on(t)));
        form("Put +(" + NUMBER + ") ((?:first|double) strike|\\S+) counters? on (.+)", m -> with(thing(m.group(3)), t -> "Coloque " + counters(m.group(1), m.group(2)) + " " + on(t)));
        form("Remove (?:up to )?(" + NUMBER + "|all) +(?:(\\S+) )?counters? from (.+)", m -> with(thing(m.group(3)), t -> "Remova "
                + ("all".equals(m.group(1)) ? "todos os marcadores" : m.group(2) == null ? counted(m.group(1), "marcador", "marcadores", false) : counters(m.group(1), m.group(2))) + " " + of(t)));
        form("Double the number of (\\S+) counters on (.+)", m -> with(thing(m.group(2)), t -> "Dobre o número de marcadores " + counter(m.group(1)) + " " + on(t)));
        form("Move (\\d+) +counters? from (.+) to (.+)", m -> with(thing(m.group(2)), a -> with(thing(m.group(3)), b -> "Mova " + counted(m.group(1), "marcador", "marcadores", false) + " " + of(a) + " para " + b)));
        form("Move (\\d+) (\\S+?) counters? from (.+) to (.+)", m -> with(thing(m.group(3)), a -> with(thing(m.group(4)), b -> "Mova " + counters(m.group(1), "P1P1".equals(m.group(2)) ? "+1/+1"
                : "M1M1".equals(m.group(2)) ? "-1/-1" : m.group(2)) + " " + of(a) + " para " + b)));
        form("(.+?)'s power and toughness are switched", m -> with(thing(m.group(1)), t -> "O poder e a resistência " + of(t) + " são trocados"));

        form("Double the number of each kind of counter on (.+)", m -> with(thing(m.group(1)), t -> "Dobre o número de marcadores de cada tipo " + on(t)));
        form("Move (a|all) counters? from (.+) to (.+)", m -> with(thing(m.group(2)), a -> with(thing(m.group(3)), b -> "Mova " + ("a".equals(m.group(1)) ? "um marcador " : "todos os marcadores ") + of(a) + " para " + b)));
        does("distributes?", "distribui", "distribuem", " (" + NUMBER + ") (\\S+) counters among (.+)", m -> with(thing(m.group(5)), t -> " " + counters(m.group(3), m.group(4)) + " entre " + t));
        does("puts?", "coloca", "colocam", " a counter on (.+)", m -> with(thing(m.group(3)), t -> " um marcador " + on(t)));
        does("puts?", "coloca", "colocam", " an? (\\S+) counter on or removes an? \\S+ counter from (.+)", m -> with(thing(m.group(4)), t -> " um marcador " + counter(m.group(3)) + " " + on(t) + " ou remove um " + of(t)));
        does("removes?", "remove", "removem", " a counter from or puts another of those counters on (.+)", m -> with(thing(m.group(3)), t -> " um marcador " + of(t) + " ou coloca outro daqueles marcadores " + on(t)));
        does("puts?", "coloca", "colocam", " (an?) (.+ counter(?:,|,? and) an?.+?) counter on (.+)", m -> with(thing(m.group(5)), t -> {
            final StringBuilder all = new StringBuilder();
            final String[] kinds = m.group(4).split(" counter(?:, and |, | and )an? ");
            for (int i = 0; i < kinds.length; i++) {
                all.append(i == 0 ? " " : i == kinds.length - 1 ? " e " : ", ").append("um marcador ").append(counter(kinds[i]));
            }
            return all + " " + on(t);
        }));
        does("puts? an? (\\S+ counter) on", "coloca", "colocam", " (.+?) and an? (\\S+) counter on (.+)", m -> with(thing(m.group(4)), a -> with(thing(m.group(6)), b ->
                " um marcador " + counter(m.group(3).replace(" counter", "")) + " " + on(a) + " e um marcador " + counter(m.group(5)) + " " + on(b))));
        does("puts?", "coloca", "colocam", " an? (?:(name|art|ability|pt) )?sticker on (.+?)(?: for the second art sticker)?", m -> with(thing(m.group(4)), t -> " um adesivo" + switch (m.group(3) == null ? "" : m.group(3)) {
            case "name" -> " de nome";
            case "art" -> " de arte";
            case "ability" -> " de habilidade";
            case "pt" -> " de poder e resistência";
            default -> "";
        } + " " + on(t)));
        does("perpetually increases?", "aumenta perpetuamente", "aumentam perpetuamente", " the intensity of (.+) by (\\S+)", m -> with(thing(m.group(3).replace(" Chorus cards", " Chorus card cards")), t -> " a intensidade " + of(t) + " em " + m.group(4)));
        form("Reselect the defender of (.+)", m -> with(thing(m.group(1)), t -> "Escolha de novo quem " + t + " está atacando"));
        form("(.+?) - Clash with an opponent", m -> m.group(1) + " - Confronte um oponente");
        form("Separate all (.+?)(?: cards)? (.+?) controls into two piles", m -> with(thing("all " + m.group(1).replaceFirst(" you control$", "") + ("creature".equals(m.group(1)) ? "s" : "")), t -> with(who(m.group(2)), w -> "Separe " + t + " que " + w.text + " controla em duas pilhas")));
        form("(.+?) assembles? (" + NUMBER + ") Contraptions", m -> with(who(m.group(1)), w -> w.text + " monta " + number(m.group(2), false) + " Aparelhos"));
        form("(.+?) must be blocked(?: this turn)? if able", m -> with(who(m.group(1)), w -> w.text + (w.many ? " devem ser bloqueadas" : " deve ser bloqueada") + " se possível"));
        form("(.+?) gains? protection from(?: and)? (.+)", m -> with(who(m.group(1)), w -> {
            final StringBuilder from = new StringBuilder();
            for (final String color : m.group(2).split(", and |, | and ")) {
                final String one = KEYWORDS.get("protection from " + color);
                if (one == null) {
                    return null;
                }
                from.append(from.isEmpty() ? "" : " e ").append(one.replaceFirst("^proteção ", ""));
            }
            return w.text + (w.many ? " ganham" : " ganha") + " proteção " + from;
        }));
        form("(.+?) gains? protection", m -> with(who(m.group(1)), w -> w.text + (w.many ? " ganham" : " ganha") + " proteção"));

        // Damage
        form("Each (.+?) deals (.+) damage (.+)", m -> with(UNKNOWN.equals(m.group(1)) ? "Cada um" : thing("each " + m.group(1)), w -> with(formed("It deals " + m.group(2) + " damage " + m.group(3)), t -> t.replaceFirst("^[Ee]la ", Matcher.quoteReplacement(w) + " "))));
        form("(.*?) ?[Dd]eals (-?\\d+|X|that much) damage (?:divided (?:as you choose |evenly \\(rounded down\\) )?)?(?:to|among)\\s+(.+)", m -> with(m.group(1).isEmpty() ? new Who("", false) : who(m.group(1)),
                w -> with(both(m.group(3)), t -> (w.text + " causa " + ("that much".equals(m.group(2)) ? "essa quantidade de dano" : m.group(2) + " de dano") + (m.group(0).contains(" divided") ? ", dividido, " : " ") + to(t)).trim())));
        form("(.+?) deals damage equal to (.+?) to (.+)", m -> with(who(m.group(1)), w -> with(amount(m.group(2)), a -> with(both(m.group(3)), t -> w.text + " causa dano igual " + a + " " + to(t)))));
        form("(.+?) fights?(?: (.+))?", m -> with(who(m.group(1)), w -> m.group(2) == null ? w.text + (w.many ? " lutam" : " luta") : with(thing(m.group(2)), t -> w.text + " luta com " + t)));

        // Tokens
        form("(.+?) creates? (" + NUMBER + ") (.+ tokens?.*(?:,| and) (?:an? )?(?:\\d+/\\d+|colorless|\\p{Lu}\\w+) .*tokens?.*)", m -> {
            final StringBuilder out = new StringBuilder();
            final String[] parts = (m.group(2) + " " + m.group(3)).split("(?<=tokens?|with [\\w ]{3,30})(?:,| and) (?=(?:an? )?(?:\\d+/\\d+|colorless|\\p{Lu}\\w+) )");
            for (int i = 0; i < parts.length; i++) {
                final String one = parts.length < 2 || !parts[i].contains("token") ? null : formed("It creates " + (parts[i].matches("(?:" + NUMBER + ") .+") ? "" : m.group(2) + " ") + parts[i]);
                if (one == null) {
                    return null;
                }
                out.append(i == 0 ? "" : i == parts.length - 1 ? " e " : ", ").append(one.replaceFirst("^[Ee]la cria ", ""));
            }
            return with(who(m.group(1)), w -> w.text + (w.many ? " criam " : " cria ") + out);
        });
        form("(.+?) creates? (" + NUMBER + ") (.*?)tokens?( with .+?| that's tapped(?: and attacking)?| that are tapped(?: and attacking)?)?", PortugueseEffects::tokens);
        form("(.+?) creates? (\\p{Lu}[^,]*(?:, [^,]+)??), a (legendary .+ creature token.*)", m -> with(formed("It creates a " + m.group(3)), t -> with(who(m.group(1)), w -> w.text + " cria " + m.group(2) + ", " + t.replaceFirst("^[Ee]la cria ", ""))));
        form("(.+?) creates? a number of (.+ tokens(?: with .+?)?) equal to (.+)", m -> with(formed(m.group(1) + " creates two " + m.group(2)), t -> with(amount(m.group(3)), a -> t.replaceFirst(" duas fichas", " fichas") + " em número igual " + a)));
        form("(.+?) creates? twice X (.+)", m -> with(formed(m.group(1) + " creates two " + m.group(2)), t -> t.replaceFirst(" duas fichas", " duas vezes X fichas")));
        form("(.+?) creates? (an?) (.+?) Role token attached to (.+)", m -> with(who(m.group(1)), w -> with(thing(m.group(4).replace(" they control", " you control")), t -> w.text + " cria uma ficha de Papel " + role(m.group(3)) + " anexada " + to(t))));
        form("(.+? creates? .+? tokens?) for each (.+)", m -> with(formed(m.group(1)), t -> with(each(m.group(2)), e -> t + " para cada " + e)));
        form("(.+? creates? .+? tokens?) named (\\p{Lu}[\\p{L}' ]+)", m -> with(formed(m.group(1)), t -> t + " com o nome " + m.group(2)));
        form("Create (" + NUMBER + ") (.*?)tokens?( with .+?)?", m -> with(token(m.group(1), m.group(2), m.group(3)), t -> "Crie " + t));
        form("(.+?) creates? (" + NUMBER + ") tokens? that(?:'s a copy| are copies) of (.+?)(, except (?:it has|they have) (.+))?", m -> with(who(m.group(1)), w -> with(thing(m.group(3)), t -> {
            final String keywords = m.group(4) == null ? "" : keywords(m.group(5));
            final boolean many = !m.group(2).matches("an?|one|1");
            return keywords == null ? null : w.text + (w.many ? " criam " : " cria ") + counted(m.group(2), "ficha", "fichas", true) + (many ? " que são cópias " : " que é uma cópia ") + of(t)
                    + (keywords.isEmpty() ? "" : ", exceto que " + (many ? "elas têm " : "ela tem ") + keywords);
        })));
        form("Copy (.+?)(?: (two|three|four|five) times)?", m -> with(thing(m.group(1)), t -> "Copie " + t + (m.group(2) == null ? "" : " " + number(m.group(2), true) + " vezes")));

        form("(?:\\{T\\}: )?Add ((?:\\{[^}]+\\})+)", m -> m.group(0).replace("Add", "Adicione"));
        form("Exile the top (?:(\\w+) )?cards? of " + OF + "library( face down)?", m -> "Exile " + top(m.group(1)) + " do topo do grimório" + owner(m, 2) + (m.group(4) == null ? "" : " com a face para baixo"));

        // Putting a card somewhere else
        does("search(?:es)?", "procura", "procuram", " " + OF + "library(,? .*?graveyard)? for +(.+?)(, (?:reveal|exile|put).+|, then shuffle.*)", m -> with(thing(m.group(6).trim()), t -> with(steps(m.group(7)),
                s -> (m.group(5) == null ? " no grimório" : m.group(5).contains("hand") ? " no grimório, na mão e/ou no cemitério" : " no grimório e/ou no cemitério") + owner(m, 3) + " " + t + s)));
        does("looks?", "olha", "olham", " at the top (?:(\\w+) )?cards? of (?:" + OF + ")?library", m -> " " + top(m.group(3)) + " do topo do grimório" + owner(m, 4));
        does("looks?", "olha", "olham", " at (.+?)(?:'s)? hand", m -> with(who(m.group(3)), w -> " a mão " + ofPlayer(w)));
        does("looks?", "olha", "olham", " at (.+?)(?:'s)? hand and (exiles|discards) (\\w+) of those(?: (\\w+))? cards?", m -> with(who(m.group(3)), w -> with(m.group(6) == null ? "" : each(m.group(6) + " card"), t ->
                " a mão " + ofPlayer(w) + " e " + ("exiles".equals(m.group(4)) ? "exila " : "descarta ") + number(m.group(5), false) + (t.isEmpty() ? " daqueles cards" : " " + t))));
        does("reveals?", "revela", "revelam", " the top (?:(\\w+) )?cards? of (?:" + OF + ")?library", m -> " " + top(m.group(3)) + " do topo do grimório" + owner(m, 4));
        does("exiles?", "exila", "exilam", " the top (?:(\\w+) )?cards? of (?:" + OF + ")?library(?: face down)?", m -> " " + top(m.group(3)) + " do topo do grimório" + owner(m, 4)
                + (m.group(0).endsWith("face down") ? " com a face para baixo" : ""));
        form("(.+?) (exiles|reveals) cards from (?:the top of )?their library until (?:they exile|they reveal|revealing) (.+)", m -> with(who(m.group(1)), w -> with(thing(m.group(3)), t ->
                w.text + ("exiles".equals(m.group(2)) ? " exila cards do topo do grimório até exilar " : " revela cards do topo do grimório até revelar ") + t)));
        does("put", "coloca", "colocam", " (\\w+) of them( .+?)?(?: and put the rest( .+))?", m -> with(places(m.group(4)), a -> with(places(m.group(5)), b ->
                " " + number(m.group(3), false) + " deles" + a + (m.group(5) == null ? "" : " e o restante" + b))));
        does("exile", "exila", "exilam", " (\\w+) of them( face down)?(?: and put the rest( .+))?", m -> with(places(m.group(5)), b ->
                " " + number(m.group(3), false) + " deles" + (m.group(4) == null ? "" : " com a face para baixo") + (m.group(5) == null ? "" : " e coloca o restante" + b)));
        does("put", "coloca", "colocam", " (.+?) from among them( .+?)(?: and put the rest( .+))?", m -> with(thing(m.group(3)), t -> with(places(m.group(4)), a -> with(places(m.group(5)), b ->
                " " + t + " entre eles" + a + (m.group(5) == null ? "" : " e o restante" + b)))));
        form("Put (that card|those cards)( .+?)? and (?:(?:the rest|all other cards)( .+)|exile all other cards revealed this way)", m -> with(places(m.group(2)), a -> with(places(m.group(3)), b -> {
            final boolean kept = m.group(2) != null;
            final String those = m.group(1).startsWith("that") ? "aquele card" : "aqueles cards";
            return m.group(3) == null ? (kept ? "Coloca " + those + a + " e exila" : "Exila") + " todos os outros cards revelados desta forma" : "Coloca " + those + a + " e o restante" + b;
        })));
        does("exile", "exila", "exilam", " (.+?) from among them( face down)?(?: and put the rest( .+))?", m -> with(thing(m.group(3)), t -> with(places(m.group(5)), b ->
                " " + t + " entre eles" + (m.group(4) == null ? "" : " com a face para baixo") + (m.group(5) == null ? "" : " e coloca o restante" + b))));
        does("put", "coloca", "colocam", " (\\w+) of (?:them|those cards)( .+?) and (exile the rest|the rest( .+))", m -> with(places(m.group(4)), a -> with(places(m.group(6)), b ->
                " " + number(m.group(3), false) + " deles" + a + (m.group(6) == null ? " e exila o restante" : " e o restante" + b))));
        does("look|looks", "olha", "olham", " at (.+?)(?:'s)? hand and (?:may )?(puts?|exiles?) (\\w+) of those(?: (.+?))? cards?( .+)?", m -> with(who(m.group(3)), w -> with(m.group(6) == null ? "" : each(m.group(6) + " card"), t ->
                with(places(m.group(7)), a -> " a mão " + ofPlayer(w) + " e " + (m.group(0).contains(" and may ") ? "pode " + (m.group(4).startsWith("put") ? "colocar " : "exilar ") : m.group(4).startsWith("put") ? "coloca " : "exila ")
                + number(m.group(5), false) + (t.isEmpty() ? " daqueles cards" : " " + t) + a))));
        does("conjures?", "conjura", "conjuram", " a duplicate of (.+?) into their hand", m -> with(thing(m.group(3)), t -> " uma duplicata " + of(t) + " na mão"));
        form("Look at the top (\\w+) cards? of " + OF + "library", m -> "Olhe " + top(m.group(1)) + " do topo do grimório" + owner(m, 2));
        form("Then put them back in any order", m -> "Depois, coloque-os de volta em qualquer ordem");
        form("Each player reveals the top card of .+ library", m -> "Cada jogador revela o card do topo do grimório");
        does("reveals?", "revela", "revelam", " (?:their hands?|(" + NUMBER + ") cards?( at random)? from their hand)", m -> m.group(3) == null ? " a mão"
                : " " + counted(m.group(3), "card", "cards", false) + (m.group(4) == null ? "" : " ao acaso") + " da mão");
        does("shuffles?", "embaralha", "embaralham", " their library", m -> " o grimório");
        form("Shuffle (.+?) into its owner's library", m -> with(thing(m.group(1)), t -> "Embaralhe " + t + " no grimório do dono"));
        form("(.*?) ?(?<!\\w)(may )?([Rr]eturn|[Pp]ut|[Ee]xile)(s)? +(.+)", PortugueseEffects::moved);

        // What a player chooses, plays or gains
        does("chooses?", "escolhe", "escolhem", " (.+?)(?: in their hand)?", m -> with(choice(m.group(3)), t -> " " + t + (m.group(0).endsWith(" in their hand") ? " na mão" : "")));
        does("chooses?", "escolhe", "escolhem", " (.+?) from it", m -> with(thing(m.group(3)), t -> " " + t + " dela"));
        does("names?", "nomeia", "nomeiam", " a card", m -> " um card");
        form("(.+?) (may )?(cast|play)s? (.+?)( without paying (?:its|their) mana costs?)?", m -> with(who(m.group(1)), w -> with("cards".equals(m.group(4)) ? "cards" : thing(m.group(4)), t -> {
            final boolean cast = "cast".equals(m.group(3));
            return w.text + (m.group(2) != null ? (w.many ? " podem " : " pode ") + (cast ? "conjurar " : "jogar ") : cast ? w.many ? " conjuram " : " conjura " : w.many ? " jogam " : " joga ") + t
                    + (m.group(5) == null ? "" : " sem pagar seu custo de mana");
        })));
        form("(.+?) gains? control of (.+?)(?: for as long as (.+?) ?(remains tapped|remains on the battlefield)| for as long as you control (.+))?", m -> with(who(m.group(1)), w -> with(thing(m.group(2)), t -> {
            final String host = m.group(3) != null ? m.group(3) : m.group(5);
            final String until = host == null ? "" : thing(host);
            return until == null ? null : w.text + (w.many ? " ganham" : " ganha") + " o controle " + of(t) + (host == null ? "" : m.group(5) != null ? " enquanto você controlar " + until
                    : " enquanto " + until + (m.group(4).endsWith("tapped") ? " permanecer virado" : " permanecer no campo de batalha"));
        })));
        does("sacrifices?", "sacrifica", "sacrificam", " (.+)", m -> with(thing(m.group(3)), t -> " " + t));
        form("(.+?) opens? an Attraction", m -> with(who(m.group(1)), w -> w.text + " abre uma Atração"));
        form("(.+?) assembles? a Contraption", m -> with(who(m.group(1)), w -> w.text + " monta um Aparelho"));
        form("(.+?) recruits?", m -> with(who(m.group(1)), w -> w.text + " recruta"));
        form("(.+?) pairs with another unpaired creature you control", m -> with(who(m.group(1)), w -> w.text + " forma um par com outra criatura sem par que você controla"));
        form("Roll an? d(\\d+)", m -> "Role um d" + m.group(1));
        form("Roll (\\w+) d(\\d+)", m -> "Role " + m.group(1) + " d" + m.group(2));
        form("Separate all cards (.+?) controls into two piles", m -> with(who(m.group(1)), w -> "Separe em duas pilhas todos os cards que " + w.text + " controla"));
        form("Support (\\w+)", m -> "Suporte " + m.group(1));
        form("Incubate (\\w+)", m -> "Incube " + m.group(1));
        form("Earthbend (\\w+)", m -> "Dobra de terra " + m.group(1));
        form("Airbend(?: (.+))?", m -> with(m.group(1) == null ? "" : thing(m.group(1)), t -> ("Dobra de ar: " + t).replaceFirst(": $", "")));
        form("Empower Jace (\\w+)", m -> "Fortaleça Jace " + m.group(1));
        form("Amass (?:(\\w+?)s? )?(\\w+)", m -> "Arregimente " + (m.group(1) == null ? "" : PortugueseTargets.types(m.group(1)) + " ") + m.group(2));
        form("Investigate (\\w+) times", m -> "Investigue " + number(m.group(1), true) + " vezes");
        form("When you do, (.+)", m -> with(sentence(m.group(1)), s -> "Quando fizer isso, " + uncapitalized(s, m.group(1))));
        form("Until end of turn, (.+)", m -> with(sentence(m.group(1)), s -> "Até o final do turno, " + uncapitalized(s, m.group(1))));
        form("If you do, (.+)", m -> with(sentence(m.group(1)), s -> "Se fizer isso, " + uncapitalized(s, m.group(1))));
        form("At the beginning of (the next end step|your next end step|the next cleanup step|your next upkeep|the next turn's upkeep), (.+)", m -> with(sentence(m.group(2)), s ->
                capitalized(TIMES.get(" at the beginning of " + m.group(1)).trim()) + ", " + uncapitalized(s, m.group(2))));

        // What is told to do something to a thing
        final String[][] orders = { {"Destroy", "Destrua"}, {"Sacrifice", "Sacrifique"}, {"Regenerate", "Regenere"}, {"Transform", "Transforme"}, {"Untap", "Desvire"}, {"Tap or untap", "Vire ou desvire"}, {"Tap", "Vire"},
                {"Exile", "Exile"}, {"Animate", "Anime"}, {"Goad", "Atice"}, {"Detain", "Detenha"}, {"Unattach", "Desanexe"}, {"Anexar a", "Anexar a"}, {"Assimilate", "Assimile"}, {"Discard", "Descarte"},
                {"Reveal", "Revele"}, {"Suspect", "Suspeite de"}, {"Convert", "Converta"} };
        for (final String[] order : orders) {
            form(order[0] + " (.+)", m -> with(both(m.group(1).replaceAll("[\\[\\]]", "")), t -> {
                return order[1] + ("a".equals(t) || "os".equals(t) ? "-" : " ") + t;
            }));
        }
        form("Untap up to (\\w+) Lands?", m -> "Desvire até " + number(m.group(1), false) + " terrenos");
        form("Counter (.+?)(?: unless its controller pays (.+))?", m -> with(thing(m.group(1)), t -> "Anule " + t + (m.group(2) == null ? "" : ", a menos que seu controlador " + cost(m.group(2)))));
        form("Spend this mana only to cast (.+) or activate abilities of (.+)", m -> with(described(m.group(1)), t -> with(described(m.group(2)), u -> "Gaste esse mana somente para conjurar " + t + " ou ativar habilidades de " + u)));
        form("Spend this mana only to cast (.+)", m -> with(described(m.group(1)), t -> "Gaste esse mana somente para conjurar " + t));
        form("Draw (" + NUMBER + ") cards?", m -> "Compre " + counted(m.group(1), "card", "cards", false));
        form("Remove (.+) from combat", m -> with(thing(m.group(1)), t -> "Remova " + t + " do combate"));
        form("(Gain|Lose) (\\d+|X) life", m -> ("Gain".equals(m.group(1)) ? "Ganhe " : "Perca ") + life(m.group(2)));
        // Last, because nearly everything can be "someone verbs something"
        form("(.+?) ((?:gets?|gains?|loses?|has|have|becomes?|can't|attacks?|doesn't|don't|phases? out|connives?|explores?|endures?|can|perpetually)(?: .*)?)", PortugueseEffects::changed);
    }

    /** The text with every sentence that has a translation in Portuguese. */
    static String translate(final String text) {
        if (text == null || text.isBlank()) {
            return text;
        }
        final String whole = SENTENCES.get(text.trim());
        if (whole != null) {
            return text.replace(text.trim(), whole);
        }
        // A keyword with its reminder, which says nothing new: "Populate. (Create a token that's a copy of ...)"
        final Matcher keyword = REMINDED.matcher(text);
        if (keyword.matches()) {
            final String said = sentence(keyword.group(2));
            if (said != null) {
                return keyword.group(1) + capitalized(said) + "." + keyword.group(3);
            }
        }
        // The players that share the damage come one per line
        final Matcher divided = DIVIDED.matcher(text);
        if (divided.find()) {
            return translate(divided.replaceAll("$1 "));
        }
        final Matcher m = SENTENCE_END.matcher(text);
        final StringBuilder out = new StringBuilder();
        int start = 0;
        boolean keyworded = false;
        while (start <= text.length()) {
            final boolean more = m.find();
            final String part = text.substring(start, more ? m.start() : text.length());
            final String translated = translateOne(part);
            // The reminder of a keyword that was just translated says nothing new
            if (!(keyworded && REMINDER.matcher(part.trim()).matches())) {
                out.append(translated == null ? part : translated).append(more ? m.group() : "");
            }
            keyworded = translated != null;
            if (!more) {
                break;
            }
            start = m.end();
        }
        return out.toString();
    }

    /** One sentence with its spaces and full stop, or null when it has no translation. */
    private static String translateOne(final String text) {
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        // "[Ana] Exile the top two cards of your library."
        final Matcher told = TOLD.matcher(trimmed);
        if (told.matches()) {
            return with(translateOne(told.group(2)), t -> text.replace(trimmed, told.group(1) + t));
        }
        final int lead = text.indexOf(trimmed);
        final String after = text.substring(lead + trimmed.length());
        final String known = SENTENCES.get(trimmed);
        if (known != null) {
            return text.substring(0, lead) + known + after;
        }
        final String stop = trimmed.matches("(?s).*[.,]") ? trimmed.substring(trimmed.length() - 1) : "";
        // The space before the full stop is kept, for it may be a blank
        final String said = trimmed.substring(0, trimmed.length() - stop.length());
        // An ability word keeps its name: "Landfall — ..."
        final Matcher word = ABILITY_WORD.matcher(said);
        final String name = word.find() ? word.group() : "";
        final String done = sentence(said.substring(name.length()));
        if (done == null) {
            // The card script's own words. A word or two may be a name
            final String worded = trimmed.split(" ").length < 3 ? null : PortugueseRules.translate(trimmed, List.of(), null);
            final String spoken = worded != null ? worded : byName(trimmed);
            return spoken == null ? null : text.substring(0, lead) + spoken + after;
        }
        return text.substring(0, lead) + name + capitalized(done) + stop + after;
    }

    /** "Ana chooses a permanent they control and returns it to its owner's hand.": the dictionary has what follows the name. */
    private static String byName(final String text) {
        final String then = text.startsWith("Then ") ? "Depois, " : "";
        final String said = then.isEmpty() ? text : text.substring("Then ".length());
        for (int at = said.indexOf(' '), words = 0; at > 0 && words < 8; at = said.indexOf(' ', at + 1), words++) {
            final String does = TextTranslation.rule("P|" + said.substring(at + 1));
            final Who who = does == null ? null : who(said.substring(0, at));
            if (who != null) {
                return capitalized(then + who.text + " " + does);
            }
        }
        return null;
    }

    /** A sentence without its full stop, or null. */
    private static String sentence(final String english) {
        // "minus one cards" is a count that is not known yet
        final String plain = tidied(BLANK.matcher(english.replaceAll("\\bminus \\w+ (?=cards?\\b|\\S+ counters?\\b)", "zero ")).replaceAll(" " + UNKNOWN + " ").replaceAll("\\s+", " ").trim());
        final String known = SENTENCES.get(plain + ".");
        if (known != null) {
            return known.replaceFirst("\\.$", "");
        }
        final String whole = formed(plain);
        if (whole != null) {
            return whole;
        }
        for (final Map.Entry<String, String> time : TIMES.entrySet()) {
            if (plain.endsWith(time.getKey().trim()) && plain.length() > time.getKey().length()) {
                final String rest = formed(plain.substring(0, plain.length() - time.getKey().trim().length()).trim());
                if (rest != null) {
                    return rest + time.getValue();
                }
            }
        }
        return joined(plain);
    }

    private static final Pattern UNTIL = Pattern.compile("Until end of turn, (.+)");
    private static final Pattern CONDITION = Pattern.compile("(Then )?((?:If|When|Whenever|At|As long as) [^,]+), (.+)");
    private static final Pattern FOR_EACH = Pattern.compile("(?:Then )?[Ff]or each (.+?), (.+)");
    private static final Pattern WHERE = Pattern.compile("(.+?), where X is (.+)");
    private static final Pattern STEPS_APART = Pattern.compile("(.+?),? (and|then) ((?:you |put |draw |goad ).+|(?:creates?|draws?|gains?|loses?|discards?|sacrifices?) .+)");

    /** A sentence made of two: a condition and what follows from it, or one thing and then another. Null when a part is unknown. */
    private static String joined(final String text) {
        Matcher m = UNTIL.matcher(text);
        if (m.matches()) {
            final String m1 = m.group(1);
            return with(sentence(m.group(1)), t -> "Até o final do turno, " + uncapitalized(t, m1));
        }
        m = FOR_EACH.matcher(text);
        if (m.matches()) {
            final String rest = m.group(2);
            return with(each(m.group(1)), e -> with(sentence(rest), t -> "Para cada " + e + ", " + uncapitalized(t, rest)));
        }
        m = CONDITION.matcher(text);
        if (m.matches()) {
            final String condition = PortugueseRules.translate(m.group(2) + ",", List.of(), null);
            final String rest = m.group(3);
            final String then = m.group(1) == null ? "" : "Depois, ";
            return with(condition, c -> with(sentence(rest), t -> (then.isEmpty() ? c : then + uncapitalized(c, "")) + " " + uncapitalized(t, rest)));
        }
        m = WHERE.matcher(text);
        if (m.matches()) {
            final String what = m.group(2);
            return with(sentence(m.group(1)), t -> with(amount(what), a -> t + ", sendo X igual " + a));
        }
        m = STEPS_APART.matcher(text);
        if (m.matches()) {
            final String link = "and".equals(m.group(2)) ? " e " : " e depois ";
            final String next = m.group(3);
            return with(formed(m.group(1)), t -> with(formed(next), n -> t + link + uncapitalized(n, next)));
        }
        return null;
    }

    private static final Pattern BOTH_YOURS = Pattern.compile("(\\w+) you (?:control|own)( or|,)( [\\w ]+ you (?:control|own))");

    /** The slips of the sentences that the engine puts together: "two creature you controls", "card with mana value 3 or lesses", "an Aura you own card". */
    private static String tidied(final String text) {
        final String whose = text.replaceFirst("\\bunder \\p{Lu}[\\p{L} ]*'s control$", "under their control").replaceFirst("\\bunder \\p{Lu}[\\p{L} ]*'s control(?=,)", "under their control");
        if (!whose.equals(text)) {
            return tidied(whose);
        }
        // "You Ana creates a token" and "Ana Ana creates a token" say who twice
        final String told = text.replaceFirst("^(?:You |(\\p{Lu}[\\p{L}\\d_]*) (?=\\1 ))(?=\\p{Lu}[\\p{L}\\d_]* creates? )", "");
        if (!told.equals(text)) {
            return tidied(told);
        }
        // "a red creature you control or green creature you control"
        final Matcher twice = BOTH_YOURS.matcher(text);
        if (twice.find()) {
            return tidied(twice.replaceFirst("$1$2$3"));
        }
        if (text.contains("non") && text.matches(".*\\bnon(?:isremembered|chosencard|triggeredcard|triggeredtarget|isimprinted|thisturnentered)\\b.*")) {
            // "each nonchosencard creature"
            final String rest = text.replaceFirst("\\bnon(?:isremembered|chosencard|triggeredcard|triggeredtarget|isimprinted|thisturnentered) ", "other ").replaceAll("\\bnon(?:isremembered|chosencard) ", "");
            return tidied(rest.replaceFirst("\\ban? other\\b", "another"));
        }
        if (!text.matches(".*(?: you | they |lesses|greaters|[0-9X]s | card .+ cards| ways|other ).*|.* (?:you|they) (?:own|control)s?|.* cards? you, .*")) {
            return text;
        }
        return text.replaceAll("\\b(?:you|they) (?:own|control)s? (cards?)\\b", "$1").replaceAll("\\b(cards?) (?:you|they) (?:own|control)s?\\b", "$1")
                .replaceAll("\\b(" + NUMBER + "|all) ((?:[\\w-]+ )*?[\\w-]+?)s? you controls\\b", "$1 $2s you control")
                .replaceAll("\\b(less|greater)e?rs?es\\b|\\b(less)es\\b|\\b(greater)s\\b", "$1$2$3").replaceAll("\\b(mana value|power|toughness) (\\d+|X)s\\b", "$1 $2")
                .replaceAll("\\ball ((?:[\\w-]+ )*)card (.+) cards\\b", "all $1cards $2").replace(" this ways", " this way").replaceAll("\\b(cards?) you(?= and |, )", "$1").replaceAll("\\ban? an? ", "a ")
                .replaceAll("\\b(an?|" + NUMBER + ") ((?:nonland |nontoken |non-?[a-zA-Z]+ )?)other ", "$1 other $2").replaceAll("\\ban? other\\b", "another");
    }

    private static String formed(final String text) {
        for (final Form form : FORMS) {
            final Matcher m = form.english.matcher(text);
            if (m.matches()) {
                final String done = form.portuguese.apply(m);
                if (done != null) {
                    return done.replaceAll(" {2,}", " ").trim();
                }
            }
        }
        return null;
    }

    private static <T> String with(final T part, final Function<T, String> sentence) {
        return part == null ? null : sentence.apply(part);
    }

    private static String capitalized(final String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
    }

    /** Only the first word of an order is known not to be a name. */
    private static String uncapitalized(final String text, final String english) {
        // A sentence that starts with a player's name keeps it
        return !text.split(" ")[0].equals(english.split(" ")[0]) && text.matches("(?s)(?:Ela|Ele|O|A|Você|Aquel[ea]|Est[ea]|Cada|\\p{Lu}\\p{Ll}+[eau](?:-[oa]s?)?) .*") && !NAMED.matcher(text.split(" (?=\\p{Ll})", 2)[0]).matches()
                ? text.substring(0, 1).toLowerCase(Locale.ROOT) + text.substring(1) : text;
    }

    /** Who a sentence is about: known words, something described, or names. Null when it has an unknown part. */
    private static Who who(final String text) {
        final String plain = text.trim();
        final Who known = PEOPLE.get(plain.toLowerCase(Locale.ROOT));
        if (known != null) {
            return known;
        }
        final String described = described(plain);
        if (described != null) {
            // "Outros Insetos", "Guerreiros atacantes", "As criaturas": only a plural starts without "um" or "uma"
            return new Who(described.replaceFirst("^uma ", "a ").replaceFirst("^um ", "o "), plain.matches("(?i)(?:up to )?(?:two|three|any number).*") || described.matches("\\p{L}+s(?: .+)?"));
        }
        final String names = names(plain);
        return names == null ? null : new Who(names, plain.contains(" and "));
    }

    /** Names as they are, with what the engine writes between them in Portuguese. Null when there is something else in the text. */
    private static String names(final String text) {
        final boolean named = NAMED.matcher(text).matches();
        final String between = named ? CARD_NAME.matcher(text).replaceAll("").replaceFirst("'s ability$", "").replaceAll("\\band\\b|[,\\s\\[\\]]|CARDNAME|NICKNAME|ORIGINALHOST", "") : "";
        if (!between.isEmpty() || !named && (ENGLISH.matcher(text).find() || NOT_NAME.matcher(text).find())) {
            return null;
        }
        final String names = text.replaceAll("\\[([^\\]]*)\\]", "$1").replaceAll(",? and (?=\\S)", " e ");
        return names.endsWith("'s ability") ? "a habilidade de " + names.substring(0, names.length() - "'s ability".length()) : names;
    }

    private static String described(final String text) {
        final String chosen = PortugueseTargets.chosen(text.replaceFirst("^an other ", "another ").replace(" Creature ", " creature ")
                // "a Goblin you own card" and "a Rebel permanent with mana value 3 or less card" put the noun last
                .replaceFirst("^(.+?) ((?:with mana value \\S+(?: or less)?|you own|you control)) (cards?)$", "$1 $3 $2"));
        // A name such as "Forest" is a type too
        return chosen == null || text.matches("\\p{Lu}[^ ]*") ? null : chosen.replaceAll("\\b(cards?) de cards?(?= (?:com|que|de|do|da|não)\\b|$)", "$1").replaceAll("\\b(cards?) de cards? ", "$1 de ");
    }

    /** A card or something described. Null when it has an unknown part. */
    private static String thing(final String text) {
        final String plain = text.trim();
        final Matcher named = NAMED_CARD.matcher(plain);
        if (named.matches()) {
            final String names = named.group(3).replaceAll(" and/or card named ", " e/ou ").replaceAll(", and/or card named ", " e/ou ");
            return (plain.startsWith("up to ") ? "até " : "") + counted(named.group(1), "card", "cards", false) + (named.group(2) == null ? " com o nome " : " que não tenham o nome ") + names;
        }
        final Matcher every = EVERY.matcher(plain);
        if (every.matches() && !OBJECTS.containsKey(plain.toLowerCase(Locale.ROOT))) {
            final boolean all = "all".equals(every.group(1));
            final String rest = (every.group(2) == null ? "" : "other ") + every.group(3).replaceFirst("^(\\p{Ll}[\\p{Ll}-]*s?) cards$", all ? "$1" : "$0");
            final String two = described((all ? "two " : "a ") + rest);
            if (two != null) {
                return all ? two.replaceFirst("^dois ", "todos os ").replaceFirst("^duas ", "todas as ") : two.replaceFirst("^uma? ", "cada ").replaceFirst("^(outr[oa]) ", "cada $1 ");
            }
        }
        // "zero land cards" is a number that is not known yet
        if (plain.matches("(?:up to )?zero .+ .+|(?:up to )?zero (?!cards?$)\\S+")) {
            return with(thing(plain.replaceFirst("zero", "two")), t -> t.replaceFirst("\\b(?:dois|duas)\\b", "zero"));
        }
        // The engine does not know it yet
        if (plain.isEmpty() || UNKNOWN.equals(plain)) {
            return "o alvo";
        }
        final String known = OBJECTS.get(plain.toLowerCase(Locale.ROOT));
        if (known != null) {
            return known;
        }
        if (plain.matches("(?:an?|(?:up to )?" + NUMBER + ") cards?")) {
            final boolean upTo = plain.startsWith("up to ");
            return (upTo ? "até " : "") + counted(plain.replaceFirst("^up to ", "").replaceFirst(" cards?$", ""), "card", "cards", false);
        }
        final Matcher lands = Pattern.compile("up to (" + NUMBER + ") (basic )?land cards").matcher(plain);
        if (lands.matches()) {
            return "até " + counted(lands.group(1), "card", "cards", false) + " de terreno" + (lands.group(2) == null ? "" : " básico");
        }
        // "a basic land card or a Desert card"
        if (plain.matches("an? .+ cards?(?: or| and/or|,) an? .+")) {
            final String[] kinds = plain.split("(?<=cards?) (?=or|and/or)|, ");
            final StringBuilder out = new StringBuilder();
            for (final String kind : kinds) {
                final String one = described(kind.replaceFirst("^(?:or|and/or) ", ""));
                if (one == null) {
                    return null;
                }
                out.append(out.isEmpty() ? "" : kind.startsWith("or ") ? " ou " : kind.startsWith("and/or ") ? " e/ou " : ", ").append(one);
            }
            return out.toString();
        }
        // "Basic card" and "Plains card" are written with the type in capitals
        final String described = described(plain.replaceFirst("^(an?) +Basic card$", "a basic land card"));
        return described != null ? described : names(plain);
    }

    /** One or more players or cards, each with the damage that it takes. */
    private static String both(final String text) {
        final String whole = thing(text);
        if (whole != null) {
            return whole;
        }
        final Who who = who(text);
        if (who != null) {
            return who.text;
        }
        final StringBuilder out = new StringBuilder();
        final String[] parts = text.split("(?:, | and )");
        if (parts.length < 2) {
            return text.matches(".+ \\(\\d+ damage\\)") ? text.replaceFirst("\\((\\d+) damage\\)$", "($1 de dano)") : null;
        }
        for (int i = 0; i < parts.length; i++) {
            final String damage = parts[i].replaceFirst("^.*?(?: \\((\\d+) damage\\))?$", "$1");
            final String one = both(parts[i].replaceFirst(" \\(\\d+ damage\\)$", ""));
            if (one == null) {
                return null;
            }
            out.append(i == 0 ? "" : i == parts.length - 1 ? " e " : ", ").append(one).append(damage.isEmpty() ? "" : " (" + damage + " de dano)");
        }
        return out.toString();
    }

    private static String voted(final String text) {
        final String one = thing(text);
        return one != null ? one : TextTranslation.rule("V|" + text) != null ? TextTranslation.rule("V|" + text) : text.matches("\\p{Lu}.*") ? text.replace(" or ", " ou ").replace(" and ", " e ") : null;
    }

    private static String choice(final String text) {
        return switch (text) {
            case "a creature type" -> "um tipo de criatura";
            case "a basic land type" -> "um tipo de terreno básico";
            case "a land type" -> "um tipo de terreno";
            case "a planeswalker type" -> "um tipo de planeswalker";
            case "a nonbasic land type" -> "um tipo de terreno não básico";
            case "a card type" -> "um tipo de card";
            case "a color" -> "uma cor";
            case "a color or colors" -> "uma ou mais cores";
            case "a number" -> "um número";
            case "a source" -> "uma fonte";
            case "from a list" -> "uma opção";
            case "a card to encode with Cipher" -> "uma criatura para Cifrar";
            case "odd or even" -> "ímpar ou par";
            default -> thing(text);
        };
    }

    private static final Map<String, String> EACH = new HashMap<>();

    static {
        map(EACH, "flip=lançamento|creature that died this turn=criatura que morreu neste turno|creature card put into a graveyard this way=card de criatura colocado em um cemitério desta forma"
                + "|opponent who drew a card this way=oponente que comprou um card desta forma|opponent who lost life this turn=oponente que perdeu vida neste turno|counter removed=marcador removido|opponent=oponente"
                + "|creature another target player controls=criatura que outro jogador alvo controla|card exiled from their hand this way=card exilado da mão desta forma|experience counter you have=marcador de experiência que você tem"
                + "|of its colors=uma de suas cores|{S} spent to cast this spell={S} gasto para conjurar esta mágica|mana from a Desert spent to cast this spell=mana de um Deserto gasto para conjurar esta mágica"
                + "|creature they controlled that dealt combat damage to a player this turn=criatura que ele controlava que causou dano de combate a um jogador neste turno|different result=resultado diferente|odd result=resultado ímpar"
                + "|opponent who controlled a creature returned this way=oponente que controlava uma criatura devolvida desta forma|creature card in its controller's hand=card de criatura na mão do controlador dela"
                + "|green mana symbol in those cards' mana costs=símbolo de mana verde nos custos de mana daqueles cards|nontoken creature destroyed this way=criatura que não seja ficha destruída desta forma");
    }

    /** What something is counted by. */
    private static String each(final String text) {
        final Matcher way = Pattern.compile("(.+?) (destroyed|exiled|tapped|revealed|discarded|milled|sacrificed) this way").matcher(text);
        if (way.matches()) {
            final String what = each(way.group(1));
            if (what == null) {
                return null;
            }
            final boolean she = what.matches("(?:outra )?(?:criatura|permanente|ficha|mágica).*");
            final String done = switch (way.group(2)) {
                case "destroyed" -> "destruíd";
                case "exiled" -> "exilad";
                case "tapped" -> "virad";
                case "revealed" -> "revelad";
                case "discarded" -> "descartad";
                case "milled" -> "triturad";
                default -> "sacrificad";
            };
            return what + " " + done + (she ? "a" : "o") + " desta forma";
        }
        final String known = EACH.get(text);
        if (known != null) {
            return known;
        }
        final Matcher counter = Pattern.compile("(.+?) counter on (.+)").matcher(text);
        if (counter.matches()) {
            return with(thing(counter.group(2)), t -> "marcador " + counter(counter.group(1)) + " " + on(t));
        }
        final String described = described("a " + text.replaceFirst(" (?:in|from) their graveyard$", " in your graveyard").replaceFirst(" they control$", " you control"));
        return described == null ? null : described.replaceFirst("^uma? ", "").replaceFirst(text.contains(" their graveyard") ? "no seu cemitério$" : "$^", "no cemitério dele");
    }

    private static final Map<String, String> AMOUNTS = new HashMap<>();

    static {
        map(AMOUNTS, "that artifact's mana value=ao valor de mana daquele artefato|the sacrificed creature's toughness=à resistência da criatura sacrificada|the sacrificed creature's power=ao poder da criatura sacrificada"
                + "|the sacrificed creature's mana value=ao valor de mana da criatura sacrificada|the sacrificed enchantment's mana value=ao valor de mana do encantamento sacrificado|the amount of mana spent to cast this spell=à quantidade de mana gasto para conjurar esta mágica"
                + "|the number of lands they control=ao número de terrenos que ele controla|the number of Squirrels they control=ao número de Esquilos que ele controla|twice the number of cards exiled this way=ao dobro do número de cards exilados desta forma"
                + "|the difference between those players' life totals=à diferença entre os totais de vida daqueles jogadores|the number of +1/+1 counters removed this way=ao número de marcadores +1/+1 removidos desta forma"
                + "|the damage dealt this way=ao dano causado desta forma|the amount of excess damage dealt this way=à quantidade de dano em excesso causado desta forma|the amount of excess damage dealt to that creature this way=à quantidade de dano em excesso causado àquela criatura desta forma"
                + "|the greatest toughness among creatures they control=à maior resistência entre as criaturas que ele controla|the highest mana value among creatures you control=ao maior valor de mana entre as criaturas que você controla"
                + "|the highest mana value among permanents you control=ao maior valor de mana entre as permanentes que você controla|the life you've lost this turn=à vida que você perdeu neste turno|that creature's toughness=à resistência daquela criatura"
                + "|the total life lost by all players this turn=ao total de vida perdido por todos os jogadores neste turno|the highest mana value among the discarded cards=ao maior valor de mana entre os cards descartados"
                + "|the amount of life you gained this turn=à quantidade de vida que você ganhou neste turno|the exiled creature's power=ao poder da criatura exilada|that spell's mana value=ao valor de mana daquela mágica"
                + "|the number of cards exiled this way=ao número de cards exilados desta forma|the amount of life you gained=à quantidade de vida que você ganhou|the result=ao resultado|the mana value of the exiled card=ao valor de mana do card exilado"
                + "|the excess damage dealt this way=ao dano em excesso causado desta forma|the number of attacking creatures=ao número de criaturas atacantes");
    }

    /** An amount after "igual". */
    private static String amount(final String text) {
        final Matcher m = Pattern.compile("(.+?)(?:'s)? (power|toughness|mana value)").matcher(text);
        if (m.matches()) {
            final String what = switch (m.group(2)) {
                case "power" -> "ao poder ";
                case "toughness" -> "à resistência ";
                default -> "ao valor de mana ";
            };
            final String whose = switch (m.group(1)) {
                case "its" -> "dela";
                case "the sacrificed creature" -> "da criatura sacrificada";
                case "the exiled card" -> "do card exilado";
                default -> with(who(m.group(1)), w -> of(w.text));
            };
            return whose == null ? null : what + whose;
        }
        final String known = AMOUNTS.get(text);
        if (known != null) {
            return known;
        }
        final Matcher counters = Pattern.compile("the number of (.+?) counters on (.+)").matcher(text);
        if (counters.matches()) {
            return with(thing(counters.group(2)), t -> "ao número de marcadores " + counter(counters.group(1)) + " " + on(t));
        }
        if ("the life lost this way".equals(text)) {
            return "à vida perdida desta forma";
        }
        if ("the damage dealt this way".equals(text)) {
            return "ao dano causado desta forma";
        }
        return text.startsWith("the number of ") ? with(PortugueseTargets.chosen("two " + text.substring("the number of ".length())), t -> "ao número de " + t.replaceFirst("^(?:dois|duas) ", "")) : null;
    }

    static String number(final String english, final boolean feminine) {
        final String word = NUMBERS.getOrDefault(english.toLowerCase(Locale.ROOT), english);
        return !feminine ? word : "um".equals(word) ? "uma" : "dois".equals(word) ? "duas" : word;
    }

    private static String counted(final String number, final String one, final String many, final boolean feminine) {
        return switch (number.toLowerCase(Locale.ROOT)) {
            case "zero", "0" -> (feminine ? "nenhuma " : "nenhum ") + one;
            case "that many" -> (feminine ? "essa quantidade de " : "essa quantidade de ") + many;
            case "any number of" -> "qualquer número de " + many;
            case "a", "an", "one", "1" -> number(number, feminine) + " " + one;
            default -> number(number, feminine) + " " + many;
        };
    }

    private static String life(final String number) {
        return number + ("1".equals(number) ? " ponto" : " pontos") + " de vida";
    }

    /** A keyword's name, or the text itself when it is not a known one. */
    static String keyword(final String text) {
        final String known = keywords(text);
        return known == null ? text : known;
    }

    static String counter(final String kind) {
        if (kind.matches("[+-].*")) {
            return kind;
        }
        final String lower = kind.toLowerCase(Locale.ROOT);
        final String keyword = KEYWORDS.get(lower);
        return COUNTERS.containsKey(lower) ? COUNTERS.get(lower) : "de " + (keyword != null ? keyword : lower);
    }

    private static String counters(final String number, final String kind) {
        if (kind.contains(",")) {
            return "um marcador de sua escolha entre " + String.join(", ", Stream.of(kind.split(",")).map(k -> counter("p1p1".equals(k) ? "+1/+1" : k).replaceFirst("^de ", "")).collect(Collectors.toList()));
        }
        return counted(number, "marcador", "marcadores", false) + " " + counter(kind);
    }

    /** What a token is of: its name, or its types. */
    static String typed(final String english) {
        if (english.startsWith("Eldrazi S")) {
            return "Eldrazi Spawn".equals(english) ? "Prole Eldrazi" : "Eldrazi Scion".equals(english) ? "Rebento Eldrazi" : english;
        }
        final StringBuilder out = new StringBuilder();
        for (final String word : english.trim().split(" ")) {
            final String type = switch (word) {
                case "Blood" -> "Sangue";
                case "Map" -> "Mapa";
                case "Gold" -> "Ouro";
                case "Junk" -> "Sucata";
                case "Powerstone" -> "Pedra de Energia";
                case "Mutagen" -> "Mutagênico";
                case "Lander" -> "Módulo de Pouso";
                case "Bird" -> "Ave";
                default -> PortugueseTargets.type(word);
            };
            out.append(out.isEmpty() ? "" : " ").append(type == null ? word : type);
        }
        return out.toString();
    }

    private static String role(final String name) {
        return switch (name) {
            case "Monster" -> "Monstro";
            case "Royal" -> "Realeza";
            case "Wicked" -> "Perverso";
            case "Young Hero" -> "Jovem Herói";
            case "Cursed" -> "Amaldiçoado";
            case "Sorcerer" -> "Feiticeiro";
            default -> name;
        };
    }

    private static String tokens(final Matcher m) {
        final Who who = who(m.group(1));
        final String token = token(m.group(2), m.group(3), m.group(4));
        return who == null || token == null ? null : who.text + (who.many ? " criam " : " cria ") + token;
    }

    /** "two", "1/1 white Human Soldier Token creature " and " with flying" make "duas fichas de criatura 1/1 brancas do tipo Humano Soldado com voar". */
    private static String token(final String number, final String what, final String ending) {
        final boolean many = !number.matches("(?i)an?|one|1|zero");
        final StringBuilder colors = new StringBuilder();
        final StringBuilder kinds = new StringBuilder();
        final List<String> names = new ArrayList<>();
        String stat = "";
        String state = "";
        for (final String named : what.replace("Token ", "").trim().split(" +")) {
            final String word = named.matches("(?:white|blue|black|red|green|colorless),") ? named.replace(",", "") : named;
            final String adjective = PortugueseTargets.adjective(word, true, many);
            if (word.matches(STAT)) {
                stat = " " + word;
            } else if (word.matches("tapped|attacking|legendary|snow|blue|white|black|red|green|colorless") && adjective != null) {
                if (word.matches("tapped|attacking")) {
                    state += (state.isEmpty() ? " " : " e ") + adjective;
                } else if (!"colorless".equals(word) || !stat.isEmpty()) {
                    colors.append(colors.isEmpty() ? " " : ", ").append(adjective);
                }
            } else if (word.matches("artifact|enchantment|creature|land")) {
                // The creature comes first: "criatura artefato"
                kinds.insert("creature".equals(word) ? 0 : kinds.length(), " " + PortugueseTargets.type(word));
            } else if (!word.matches("and|Token|Símbolo|token|")) {
                if (word.matches("\\p{Ll}.*") && (names.isEmpty() || !word.matches("of|the|to"))) {
                    return null;
                }
                names.add(word.replaceFirst(",$", ""));
            }
        }
        final String name = typed(String.join(" ", names));
        final int comma = colors.lastIndexOf(", ");
        if (comma > 0) {
            colors.replace(comma, comma + 2, " e ");
        }
        final String kind = !kinds.isEmpty() ? " de" + kinds + stat + colors + (names.isEmpty() ? "" : " do tipo " + name) : (names.isEmpty() ? "" : " de " + name) + stat + colors;
        String with = "";
        if (ending != null && ending.startsWith(" with ")) {
            final String listed = ending.substring(" with ".length());
            // An ability of its own is written out in quotes, as on the card
            final String keywords = quotedOr(listed);
            if (keywords == null) {
                return null;
            }
            with = " com " + keywords;
        } else if (ending != null) {
            state = many ? " viradas" : " virada";
            state += ending.endsWith("attacking") ? " e atacando" : "";
        }
        return counted(number, "ficha", "fichas", true) + kind + state + with;
    }

    /** Keywords, or abilities in quotes. An ability with no translation stays as the card says it. */
    private static String quotedOr(final String listed) {
        final int quote = listed.indexOf('"');
        if (quote < 0 || quote == listed.length() - 1 || !listed.endsWith("\"")) {
            return keywords(listed);
        }
        final String whole = PortugueseRules.translate(listed.substring(quote), List.of(), null);
        final String inside = whole != null ? null : PortugueseRules.translate(listed.substring(quote + 1, listed.length() - 1), List.of(), null);
        final String ability = inside == null ? whole : "\"" + inside + "\"";
        final String first = listed.substring(0, quote).replaceFirst(",? and $", "");
        final String before = first.isBlank() ? "" : keywords(first);
        return before == null ? null : (before.isEmpty() ? "" : before + " e ") + (ability == null ? listed.substring(quote) : ability);
    }

    private static String keywords(final String list) {
        final StringBuilder out = new StringBuilder();
        final String[] parts = list.trim().replaceAll("[\\[\\]]", "").replaceFirst("protection from your choice of .+", "protection from the chosen color").split("(?:, and |, | and )");
        for (int i = 0; i < parts.length; i++) {
            final String keyword = KEYWORDS.get(parts[i].trim().toLowerCase(Locale.ROOT));
            final String known = keyword != null ? keyword : keywordWithMore(parts[i].trim());
            if (known == null) {
                return null;
            }
            out.append(i == 0 ? "" : i == parts.length - 1 ? " e " : ", ").append(known);
        }
        return out.toString();
    }

    private static String keywordWithMore(final String text) {
        final Matcher m = Pattern.compile("(?i)(ward|toxic|devour|enchant|landwalk|firebending|bushido|annihilator|afflict|rampage|crew|equip)[: ](.+)").matcher(text);
        if (!m.matches()) {
            return null;
        }
        final String more = m.group(2);
        return switch (m.group(1).toLowerCase(Locale.ROOT)) {
            case "ward" -> "salvaguarda " + more;
            case "devour" -> "devorar " + more;
            case "toxic" -> "tóxico " + more;
            case "firebending" -> "dobra de fogo " + more;
            case "bushido" -> "bushido " + more;
            case "annihilator" -> "aniquilador " + more;
            case "afflict" -> "afligir " + more;
            case "rampage" -> "fúria " + more;
            case "crew" -> "tripular " + more;
            case "equip" -> "equipar " + more;
            case "enchant" -> "encantar " + (PortugueseTargets.type(more) == null ? "criatura" : PortugueseTargets.type(more));
            default -> with(PortugueseTargets.type(more), t -> "travessia de " + t);
        };
    }

    /** The words with a preposition, joined as Portuguese joins them with an article. */
    private static String on(final String thing) {
        return joined("em", thing);
    }

    private static String of(final String thing) {
        return joined("de", thing);
    }

    private static String ofPlayer(final Who who) {
        return of(who.text);
    }

    private static String to(final String thing) {
        return thing.matches("os? .*") ? "a" + thing : thing.startsWith("a ") ? "à" + thing.substring(1) : thing.startsWith("as ") ? "às" + thing.substring(2) : thing.startsWith("aquel") ? "à" + thing.substring(1) : "a " + thing;
    }

    private static String joined(final String preposition, final String thing) {
        final boolean in = "em".equals(preposition);
        if (thing.matches("(?:os?|as?|aquel\\p{Ll}+|est[ea]s?|el[ea]s?) .*|el[ea]s?")) {
            return (in ? "n" : "d") + thing;
        }
        return "a".equals(thing) ? in ? "nela" : "dela" : "os".equals(thing) ? in ? "neles" : "deles" : preposition + " " + thing;
    }

    private static String top(final String number) {
        return number == null ? "o card" : "zero".equals(number) ? "nenhum card" : "X".equals(number) || number.matches("\\d+|\\p{Ll}+") ? "one".equals(number) ? "o card" : "os " + number(number, false) + " cards" : "os cards";
    }

    /** Whose library it is, when the sentence names someone else. */
    private static String owner(final Matcher m, final int group) {
        final String name = m.group(group) != null ? m.group(group) : m.group(group + 1);
        final Who who = name == null ? null : who(name);
        return who == null ? "" : " " + ofPlayer(who);
    }

    private static final Map<String, String> ZONE = Map.of("graveyard", "do cemitério", "graveyards", "dos cemitérios", "hand", "da mão", "library", "do grimório", "exile", "do exílio",
            "battlefield", "do campo de batalha", "sideboard", "do sideboard", "command zone", "da zona de comando", "outside the game", "de fora do jogo", "in exile", "do exílio");
    private static final String ONE_ZONE = "(?:(?:their |your |the )?(?:graveyards?|hand|library|exile|battlefield|sideboard|command zone)|outside the game|in exile)";
    private static final Pattern ZONES = Pattern.compile(" from " + ONE_ZONE + "(?:(?:, | or )" + ONE_ZONE + ")*(?= |$)");

    /** One or more places, each with the space before it. Null when one is unknown. */
    private static String places(final String text) {
        final StringBuilder out = new StringBuilder();
        String rest = text == null ? "" : " " + text.trim();
        while (!rest.isBlank()) {
            String found = null;
            for (final String place : PLACES.keySet()) {
                if (rest.toLowerCase(Locale.ROOT).startsWith(place) && (rest.length() == place.length() || rest.charAt(place.length()) == ' ') && (found == null || place.length() > found.length())) {
                    found = place;
                }
            }
            final Matcher zones = ZONES.matcher(rest);
            if (zones.lookingAt() && (found == null || zones.end() > found.length())) {
                final StringBuilder from = new StringBuilder();
                final String[] all = zones.group().split(", | or ");
                for (int i = 0; i < all.length; i++) {
                    from.append(i == 0 ? " " : i == all.length - 1 ? " ou " : ", ").append(ZONE.get(all[i].trim().replaceFirst("^from ", "").replaceFirst("^(?:their|your|the) ", "")));
                }
                out.append(from);
                rest = rest.substring(zones.end());
                continue;
            }
            if (found == null) {
                return null;
            }
            out.append(PLACES.get(found));
            rest = rest.substring(found.length());
        }
        return out.toString();
    }

    private static final Map<String, String> STEPS = new HashMap<>();

    static {
        map(STEPS, "reveals it=revela-o|reveals them=revela-os|reveal it=revela-o|reveal them=revela-os|exiles it=exila-o|exiles them=exila-os|exile it=exila-o|puts it=coloca-o|puts them=coloca-os|put it=coloca-o|put them=coloca-os"
                + "|then shuffles=e depois embaralha|then shuffle=e depois embaralha");
    }

    /** "no campo de batalha, virado" for what goes there: "duas criaturas" make it "viradas". Null for no place. */
    private static String agreed(final String what, final String place) {
        if (place == null || !place.contains(", virado")) {
            return place;
        }
        final boolean many = what.matches("(?:até )?(?:dois|duas|três|quatro|cinco|seis|sete|oito|nove|dez|zero|X|\\d+|os|as|todos|todas|aquel[ae]s|est[ae]s|qualquer número|essa quantidade)(?: .*)?");
        final boolean she = what.matches("(?:até )?(?:uma|duas|as?|todas|aquelas?|estas?|outras?)(?: .*)?|.*?\\b(?:criatura|permanente|ficha)s?\\b.*") && !what.contains("card");
        final String ending = (she ? "a" : "o") + (many ? "s" : "");
        return place.replaceFirst("virado(?: e atacando)?", "virad" + ending + (place.contains(" e atacando") ? " e atacando" : "")).replaceFirst("(, virad[oa]s?) sob", "$1, sob");
    }

    /** What is done with a card found in the library: ", reveals it, puts it into their hand, then shuffles". */
    private static String steps(final String text) {
        final StringBuilder out = new StringBuilder();
        for (final String said : text.replaceFirst("^, ", "").split(", ")) {
            final String step = said.replaceFirst(" if they searched their library$| their library$", "").replaceFirst("put(s?) that card", "put$1 it");
            final Matcher m = Pattern.compile("((?:reveals?|exiles?|puts?) (?:it|them)|then shuffles?)( .+)?").matcher(step.trim());
            final String place = m.matches() ? agreed(m.group(1).endsWith("them") ? "os" : "o", places(m.group(2))) : null;
            if (place == null) {
                return null;
            }
            out.append("then".equals(step.trim().split(" ")[0]) ? out.toString().matches(".*, virad[oa]s?") ? ", " : " " : ", ").append(STEPS.get(m.group(1))).append(place).append(said.endsWith("they searched their library") ? ", se procurou no grimório" : "");
        }
        return out.toString();
    }

    /** A card that goes from one place to another. */
    private static String moved(final Matcher m) {
        final Who who = m.group(1).isBlank() ? null : who(m.group(1));
        if (who == null && !m.group(1).isBlank() || who == null && m.group(4) != null) {
            return null;
        }
        final String verb = m.group(3).toLowerCase(Locale.ROOT);
        final boolean may = m.group(2) != null;
        final boolean many = who != null && who.many;
        final String does = switch (verb) {
            case "return" -> who == null ? "Devolva" : may ? "devolver" : many ? "devolvem" : "devolve";
            case "put" -> who == null ? "Coloque" : may ? "colocar" : many ? "colocam" : "coloca";
            default -> who == null ? "Exile" : may ? "exilar" : many ? "exilam" : "exila";
        };
        final String rest = m.group(5);
        // The places start at the first word from which everything is one
        for (int at = rest.indexOf(' '); ; at = rest.indexOf(' ', at + 1)) {
            final String what = thing(at < 0 ? rest : rest.substring(0, at));
            final String where = at < 0 ? "" : places(rest.substring(at));
            if (what != null && where != null) {
                final String verbed = (who == null ? "" : who.text + (may ? many ? " podem " : " pode " : " ")) + does;
                return "a".equals(what) || "os".equals(what) ? verbed + "-" + what + agreed(what, where) : verbed + " " + what + agreed(what, where);
            }
            if (at < 0) {
                return null;
            }
        }
    }

    /** "gets +2/+2 until end of turn and can't be blocked this turn" */
    private static final Pattern TWICE = Pattern.compile("(.+ until end of turn) and ((?:can't|must|attacks|gains?) .+)");
    private static final Pattern AND = Pattern.compile(",? and +(?=(?:gets?|gains?|loses?|has|have|becomes?|can't|attacks?|doesn't) )");

    /** What happens to a creature or another permanent: "gets +1/+1 and gains flying until end of turn". */
    private static String changed(final Matcher m) {
        final Who who = who(m.group(1));
        if (who == null) {
            return null;
        }
        final Matcher twice = TWICE.matcher(m.group(2));
        if (twice.matches()) {
            return with(formed(m.group(1) + " " + twice.group(1)), a -> with(formed("It " + twice.group(2)), b -> a + " e " + b.replaceFirst("^[Ee]la ", "")));
        }
        String rest = m.group(2).replaceAll("(?<=\\w)until end of turn$", " until end of turn").trim();
        String time = "";
        for (final Map.Entry<String, String> entry : TIMES.entrySet()) {
            if (rest.endsWith(entry.getKey())) {
                time = entry.getValue();
                rest = rest.substring(0, rest.length() - entry.getKey().length()).trim();
                break;
            }
        }
        final StringBuilder out = new StringBuilder(who.text);
        final String[] parts = AND.split(rest);
        for (int i = 0; i < parts.length; i++) {
            final String one = change(parts[i].trim(), who.many);
            if (one == null) {
                return null;
            }
            out.append(i == 0 ? " " : i == parts.length - 1 ? " e " : ", ").append(one);
        }
        return out + time;
    }

    private static String change(final String text, final boolean many) {
        final Matcher m = Pattern.compile("(gets?|gains?|loses?|has|have|becomes?)(?: (.+))?").matcher(text);
        if (!m.matches()) {
            return switch (text) {
                case "can't block" -> many ? "não podem bloquear" : "não pode bloquear";
                case "can't attack" -> many ? "não podem atacar" : "não pode atacar";
                case "can't attack or block" -> many ? "não podem atacar nem bloquear" : "não pode atacar nem bloquear";
                case "can block an additional creature each combat" -> "pode bloquear uma criatura adicional a cada combate";
                case "can't be blocked" -> many ? "não podem ser bloqueadas" : "não pode ser bloqueada";
                case "phases out", "phase out" -> many ? "saem de fase" : "sai de fase";
                case "connives", "connive" -> many ? "usam Acobertar" : "usa Acobertar";
                case "explores", "explore" -> many ? "exploram" : "explora";
                case "attacks if able", "attack if able" -> many ? "atacam se estiverem aptas" : "ataca se estiver apta";
                case "attacks this turn if able", "attack this turn if able" -> many ? "atacam neste turno se estiverem aptas" : "ataca neste turno se estiver apta";
                case "doesn't untap during its controller's next untap step" -> "não desvira durante a próxima etapa de desvirar de seu controlador";
                case "don't untap during their controller's next untap step", "don't untap during their controllers' next untap steps" -> "não desviram durante a próxima etapa de desvirar de seus controladores";
                case "perpetually specializes into the chosen color" -> "se especializa perpetuamente na cor escolhida";
                default -> text.matches("endures? \\w+") ? "usa Resistir " + text.substring(text.lastIndexOf(' ') + 1) : null;
            };
        }
        final String what = m.group(2);
        if (what == null) {
            return null;
        }
        final String keywords = quotedOr(what);
        return switch (m.group(1)) {
            case "get", "gets" -> what.matches(STAT) ? (many ? "recebem " : "recebe ") + what : null;
            case "gain", "gains" -> keywords == null ? null : (many ? "ganham " : "ganha ") + keywords;
            case "lose", "loses" -> "all abilities".equals(what) ? many ? "perdem todas as habilidades" : "perde todas as habilidades" : keywords == null ? null : (many ? "perdem " : "perde ") + keywords;
            case "has", "have" -> {
                final Matcher base = Pattern.compile("base (power and toughness|power|toughness) (\\S+)").matcher(what);
                yield base.matches() ? (many ? "têm " : "tem ") + switch (base.group(1)) {
                    case "power" -> "poder básico ";
                    case "toughness" -> "resistência básica ";
                    default -> "poder e resistência básicos ";
                } + base.group(2) : keywords == null ? null : (many ? "têm " : "tem ") + keywords;
            }
            default -> with(became(what), t -> (many ? "se tornam " : "se torna ") + t);
        };
    }

    private static final Pattern COLORED = Pattern.compile("((?:white|blue|black|red|green|colorless)(?:(?:, | and )(?:white|blue|black|red|green))*)(?: (?:an? )?(.+))?");

    /** What something becomes: a colour, or its types. */
    private static String became(final String text) {
        switch (text) {
            case "type of player's choice", "type of that player's choice":
                return "do tipo escolhido pelo jogador";
            case "color of player's choice", "color of that player's choice":
                return "da cor escolhida pelo jogador";
            case "a copy of itself":
                return "uma cópia de si mesma";
            default:
        }
        if (text.startsWith("a copy of ")) {
            return with(thing(text.substring("a copy of ".length())), t -> "uma cópia " + of(t));
        }
        final String color = PortugueseTargets.adjective(text, true, false);
        if (color != null) {
            return color;
        }
        if ("all".equals(text)) {
            return "de todas as cores";
        }
        // "blue and black a creature Elemental": the colours come before the types
        final Matcher colored = COLORED.matcher(text);
        if (colored.matches() && colored.group(2) != null) {
            final StringBuilder colors = new StringBuilder();
            final boolean she = colored.group(2).contains("creature");
            final String[] all = colored.group(1).split(", | and ");
            for (int i = 0; i < all.length; i++) {
                colors.append(i == 0 ? " " : i == all.length - 1 ? " e " : ", ").append(PortugueseTargets.adjective(all[i], she, false));
            }
            return with(became(colored.group(2)), t -> t + colors);
        }
        final List<String> types = new ArrayList<>();
        boolean creature = false;
        String legend = "";
        for (final String word : text.replaceFirst("^an? ", "").split(" ")) {
            if (word.matches("(?i)legendary|basic|snow")) {
                legend += " " + word.toLowerCase(Locale.ROOT);
                continue;
            }
            final String translated = PortugueseTargets.type(word);
            // "Golem" and "Horror" are the same in both
            final String type = translated == null && word.matches("\\p{Lu}[\\p{L}-]+") ? word : translated;
            if (type == null) {
                return null;
            }
            if ("creature".equalsIgnoreCase(word)) {
                creature = true;
                types.add(0, type);
            } else {
                types.add(type);
            }
        }
        if (types.isEmpty()) {
            return legend.isBlank() ? null : PortugueseTargets.adjective(legend.trim(), true, false);
        }
        final boolean she = creature || types.get(0).matches(".*a|permanente");
        final String described = legend.isBlank() ? "" : " " + PortugueseTargets.adjective(legend.trim().split(" ")[0], she, false);
        return (she ? "uma " : "um ") + String.join(" ", types) + described;
    }

    private static final Pattern COST_PART = Pattern.compile("(PayLife|Discard|Sac|Blight)<([^/>]+)(?:/([^/>]+))?[^>]*>");

    /** A cost that a player may pay, as the scripts write it: "{2}" or "{PayLife<3>}". */
    private static String cost(final String text) {
        final Matcher m = COST_PART.matcher(text);
        final StringBuilder out = new StringBuilder();
        while (m.find()) {
            final String what = m.group(3) == null ? null : PortugueseTargets.chosen("a " + m.group(3).toLowerCase(Locale.ROOT));
            out.append(out.isEmpty() ? "" : " e ").append(switch (m.group(1)) {
                case "PayLife" -> "pague " + life(m.group(2));
                case "Discard" -> "descarte " + counted(m.group(2), "card", "cards", false) + ("Random".equals(m.group(3)) ? " ao acaso" : "");
                case "Sac" -> "sacrifique " + (what == null ? "o que o custo pede" : "1".equals(m.group(2)) ? what : m.group(2) + " " + PortugueseTargets.chosen("two " + m.group(3).toLowerCase(Locale.ROOT) + "s").replaceFirst("^\\S+ ", ""));
                default -> "use Definhar " + m.group(2);
            });
        }
        final String mana = COST_PART.matcher(text).replaceAll("").replaceAll("[{} ]+", " ").trim();
        return mana.isEmpty() ? out.toString() : "pague " + (text.contains("<") ? "{" + mana.replace(" ", "}{") + "}" : text) + (out.isEmpty() ? "" : " e " + out);
    }
}
