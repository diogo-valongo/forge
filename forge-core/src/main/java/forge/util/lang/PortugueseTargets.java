package forge.util.lang;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates the target and choice prompts of the card scripts ("Select target creature an opponent controls") to Portuguese. The scripts hold
 * more than two thousand of them, nearly all with the same few parts, so the parts are translated. A prompt with an unknown part is left as it is.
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

    private static final Pattern OPENING = Pattern.compile("(for each (opponent|player), )?(you may )?(secretly )?"
            + "(select|choose|destroy|exile|sacrifice|counter|tap|goad)? ?(.*?)\\.?", Pattern.CASE_INSENSITIVE);

    private static final Map<String, String> VERBS = Map.of("select", "escolher", "choose", "escolher", "destroy", "destruir", "exile", "exilar",
            "sacrifice", "sacrificar", "counter", "anular", "tap", "virar", "goad", "atiçar");
    private static final Map<String, String> ORDERS = Map.of("select", "escolha", "choose", "escolha", "destroy", "destrua", "exile", "exile",
            "sacrifice", "sacrifique", "counter", "anule", "tap", "vire", "goad", "atice");

    private static final String NUMBER = "one|two|three|four|five|six|eight|X|2";
    /** Every part takes the space before it. */
    private static final Pattern COUNT = Pattern.compile("(?: (any number of|up to that many|up to|one or two|one, two,? or three|an?|another|" + NUMBER + "))?"
            + "( up to)?(?: (" + NUMBER + "))?((?: (?:another|other|targets?|a target))*)(?: (.*)|)", Pattern.CASE_INSENSITIVE);

    private static final Map<String, String> COUNTS = Map.of("one", "um", "two", "dois", "three", "três", "four", "quatro", "five", "cinco", "six", "seis",
            "eight", "oito", "x", "X", "2", "dois");

    private static final Map<String, Noun> NOUNS = new HashMap<>();
    private static final Map<String, Adjective> ADJECTIVES = new HashMap<>();
    private static final Map<String, String> ENDINGS = new HashMap<>();
    /** What a target is for, which the scripts write after it. */
    private static final Map<Pattern, String> PURPOSES = new LinkedHashMap<>();

    /** The card types and other nouns that a "card", a "spell" or a "token" may be of, written as English=singular/plural, with a star when feminine. */
    private static final String THINGS = "creature=*criatura/criaturas|permanent=*permanente/permanentes|land=terreno/terrenos|artifact=artefato/artefatos"
            + "|enchantment=encantamento/encantamentos|planeswalker=planeswalker/planeswalkers|player=jogador/jogadores|opponent=oponente/oponentes"
            + "|spell=*mágica/mágicas|ability=*habilidade/habilidades|card=card/cards|token=*ficha/fichas|instant=*mágica instantânea/mágicas instantâneas"
            + "|sorcery=feitiço/feitiços|instantsorcery=*mágica instantânea ou feitiço/mágicas instantâneas ou feitiços|battle=*batalha/batalhas"
            + "|commander=comandante/comandantes|attacker=atacante/atacantes|saga=*Saga/Sagas|kindred=tribal/tribais|outlaw=fora da lei/fora da lei";

    /** Subtypes, written in the same way. Those that end in a vowel take an s in the plural. */
    private static final String SUBTYPES = "Ally=Aliado|Angel=Anjo|Arcane=Arcana|Assassin=Assassino|Assembly-Worker=Operário-de-Linha-de-Montagem|Attraction=*Atração/Atrações"
            + "|Aura=*Aura|Barbarian=Bárbaro|Bat=Morcego|Bear=Urso|Beast=*Besta|Beeble=Beeble|Bird=*Ave|Blinkmoth=Blinkmoth|Blood=Sangue|Bolas=Bolas"
            + "|Brushwagg=Tojo|Cat=Felino|Cave=*Caverna|Chimera=*Quimera|Cleric=Clérigo|Contraption=Aparelho|Curse=*Maldição/Maldições|Demon=Demônio"
            + "|Detective=Detetive|Devil=Diabo|Dinosaur=Dinossauro|Djinn=Gênio|Doctor=Doutor/Doutores|Dog=Sabujo|Dragon=Dragão/Dragões"
            + "|Dwarf=Anão/Anões|Efreet=Efrite|Eldrazi=Eldrazi|Elemental=Elemental/Elementais|Elephant=Elefante|Elf=Elfo|Equipment=Equipamento|Faerie=*Fada"
            + "|Food=*Comida|Forest=*Floresta|Fox=*Raposa|Frog=Sapo|Fungus=Fungo|Gate=Portão/Portões|Giant=Gigante|Gideon=Gideon|Goat=Bode|Goblin=Goblin/Goblins"
            + "|God=Deus/Deuses|Golem=Golem/Golens|Gorgon=*Górgona|Griffin=Grifo|Halfling=Pequenino|Hero=Herói|Horse=Cavalo|Human=Humano|Insect=Inseto"
            + "|Island=*Ilha|Jace=Jace|Kavu=Kavu|Kithkin=Kithkin/Kithkin|Klingon=Klingon/Klingons|Knight=Cavaleiro|Kraken=Kraken/Krakens|Lizard=Lagarto|Mercenary=Mercenário"
            + "|Merfolk=Tritão/Tritões|Minotaur=Minotauro|Mount=*Montaria|Mountain=*Montanha|Mouse=Camundongo|Mutant=Mutante|Myr=Myr/Myr|Ninja=Ninja|Ooze=Lodo"
            + "|Orc=Orc/Orcs|Otter=*Lontra|Ox=Boi|Phoenix=*Fênix/Fênix|Pilot=Piloto|Pirate=Pirata|Plains=*Planície|Plant=*Planta|Raccoon=Guaxinim/Guaxinins|Rat=Rato"
            + "|Rebel=Rebelde|Reflection=Reflexo|Robot=Robô|Rogue=Ladino|Room=*Sala|Phyrexian=Phyrexiano|Serpent=*Serpente|Thopter=Tóptero|Treasure=Tesouro|Monk=Monge|Dalek=Dalek/Daleks|Incubator=*Incubadora|Planet=Planeta|Case=Caso|Salamander=*Salamandra|Samurai=Samurai|Scarecrow=Espantalho|Shade=*Sombra"
            + "|Shapeshifter=Metamorfo|Shark=Tubarão/Tubarões|Shrine=Sacrário|Skeleton=Esqueleto|Sliver=Fractius/Fractius|Snake=*Cobra|Soldier=Soldado"
            + "|Spacecraft=*Espaçonave|Specter=Espectro|Spider=*Aranha|Spirit=Espírito|Squirrel=Esquilo|Swamp=Pântano|Thrull=Thrull/Thrulls|Treefolk=Ent/Ents"
            + "|Turtle=*Tartaruga|Tyvar=Tyvar|Vampire=Vampiro|Vehicle=Veículo|Villain=Vilão/Vilões|Wall=*Barreira|Warlock=Bruxo|Warrior=Guerreiro|Werewolf=Lobisomem/Lobisomens"
            + "|Wizard=Mago|Wolf=Lobo|Wraith=*Aparição/Aparições|Zombie=Zumbi"
            + "|Adventure=*Aventura|Advisor=Conselheiro|Aetherborn=Etergênito|Alien=Alienígena|Android=Androide|Antelope=Antílope|Ape=Símio|Archer=Arqueiro"
            + "|Archon=Arconte|Armadillo=Tatu|Artificer=Artesão/Artesões|Atog=Atogue|Aurochs=Auroques|Avatar=Avatar/Avatares|Background=Antecedente|Badger=Texugo"
            + "|Bard=Bardo|Basilisk=Basilisco|Beaver=Castor/Castores|Beholder=Observador/Observadores|Berserker=Amoque|Bison=Bisão/Bisões|Boar=Javali|Book=Livro"
            + "|Bringer=Portador/Portadores|Camel=Camelo|Capybara=*Capivara|Carrier=Portador/Portadores|Cartouche=*Cártula|Centaur=Centauro|Chef=Chef|Child=*Criança"
            + "|Chorus=Coro|Citizen=Cidadão/Cidadãos|Class=*Classe|Clown=Palhaço|Clue=*Pista|Cockatrice=Cocatriz/Cocatrizes|Construct=Constructo|Cow=*Vaca"
            + "|Coward=Covarde|Coyote=Coiote|Crab=Caranguejo|Crocodile=Crocodilo|Cyclops=Ciclope|Demigod=Semideus|Desert=Deserto|Drake=Dragonete|Dreadnought=Couraçado"
            + "|Drone=Zangão/Zangões|Druid=Druida|Dryad=*Dríade|Duck=Pato|Echidna=Equidna|Egg=Ovo|Elder=Ancião/Anciãos|Elk=Alce|Employee=Funcionário|Eternal=Eterno"
            + "|Eye=Olho|Ferret=Furão/Furões|Fish=Peixe|Flagbearer=Portador de bandeira/Portadores de bandeira|Fortification=*Fortificação/Fortificações"
            + "|Fractal=Fractal/Fractais|Gamer=Jogador/Jogadores|Gargoyle=*Gárgula|Germ=Germe|Giraffe=*Girafa|Glimmer=Vislumbre|Gnoll=Gnoll|Gnome=Gnomo"
            + "|Gremlin=Gremlin|Guest=Convidado|Hag=*Bruxa|Hamster=Hamster/Hamsters|Harpy=*Harpia|Hedgehog=Ouriço|Hellion=Avernal/Avernais|Hippo=Hipopótamo"
            + "|Hippogriff=Hipogrifo|Homarid=*Homárida|Homunculus=Homúnculo|Hydra=*Hidra|Hyena=*Hiena|Illusion=*Ilusão/Ilusões|Imp=Diabrete"
            + "|Incarnation=*Encarnação/Encarnações|Inhuman=Inumano|Inkling=Inkling|Inquisitor=Inquisidor/Inquisidores|Jackal=Chacal/Chacais"
            + "|Jellyfish=*Água-viva/Águas-vivas|Judge=Juiz/Juízes|Kangaroo=Canguru|Kirin=Kirin|Kobold=Kobold|Kor=Kor/Kor|Lair=Covil/Covis|Lamia=*Lâmia"
            + "|Leech=*Sanguessuga|Lemur=Lêmure|Lesson=*Lição/Lições|Leviathan=Leviatã|Lobster=*Lagosta|Locus=Local/Locais|Mammoth=Mamute|Manticore=*Mantícora"
            + "|Masticore=*Mastícora|Mine=*Mina|Minion=Assecla|Mite=Ácaro|Mole=*Toupeira|Mongoose=Mangusto|Monkey=Macaco|Moogle=Moogle"
            + "|Moonfolk=Cidadão-da-lua/Cidadãos-da-lua|Mystic=Místico|Nautilus=Náutilo|Nephilim=Nefilim/Nefilins|Nightmare=Pesadelo|Noble=Nobre|Nomad=Nômade"
            + "|Nymph=*Ninfa|Octopus=Polvo|Officer=Oficial/Oficiais|Ogre=Ogro|Omen=Presságio|Ouphe=Trasgo|Oyster=*Ostra|Pangolin=Pangolim/Pangolins|Peasant=Plebeu"
            + "|Pegasus=Pégaso|Performer=Artista|Pest=*Peste|Plan=Plano|Platypus=Ornitorrinco|Porcupine=Porco-espinho/Porcos-espinhos|Possum=Gambá|Power-Plant=*Usina"
            + "|Praetor=Pretor/Pretores|Primarch=Primarca|Processor=Processador/Processadores|Rabbit=Coelho|Ranger=Guardião/Guardiões|Rhino=Rinoceronte"
            + "|Rigger=Montador/Montadores|Rune=*Runa|Sable=*Zibelina|Sand=*Areia|Saproling=*Saprófita|Balloon=Balão/Balões|Caribou=Caribu|Prism=Prisma|Lander=Módulo de Pouso/Módulos de Pouso|Horror=Horror|Satyr=Sátiro|Scientist=Cientista|Scorpion=Escorpião/Escorpiões"
            + "|Scout=Batedor/Batedores|Seal=*Foca|Shaman=Xamã|Sheep=*Ovelha|Siege=Cerco|Siren=*Sirena|Skunk=Cangambá|Sloth=*Preguiça|Slug=*Lesma"
            + "|Snail=Caracol/Caracóis|Sorcerer=Feiticeiro|Spellshaper=Magimodelador/Magimodeladores|Sphere=*Esfera|Sphinx=*Esfinge|Spike=Espículo|Sponge=*Esponja"
            + "|Spy=Espião/Espiões|Squid=*Lula|Starfish=*Estrela-do-mar/Estrelas-do-mar|Stone=*Pedra|Survivor=Sobrevivente|Symbiote=Simbionte|Synth=Sintético"
            + "|Tiefling=Tiferino|Tower=*Torre|Town=*Cidade|Toy=Brinquedo|Trap=*Armadilha|Tribble=Tribble|Trilobite=Trilobita|Troll=Trol/Trols|Tyranid=Tiranídeo"
            + "|Unicorn=Unicórnio|Urza's=De Urza/De Urza|Varmint=*Vermina|Vedalken=Vedalkeano|Walrus=*Morsa|Weasel=*Doninha|Weird=Bizarro|Whale=*Baleia"
            + "|Wolverine=Carcaju|Wombat=Vombate|Worm=Verme|Wurm=Vorme|Yeti=Yeti|Servo=Servomecanismo|Shard=Estilhaço|Army=Exército|Scion=Rebento|Spawn=*Prole";

    static {
        nouns(THINGS);
        nouns(SUBTYPES);
        adjectives("tapped=virad|untapped=desvirad|legendary=lendári|nonlegendary=não lendári|basic=básic|nonbasic=não básic|white=branc|black=pret|red=vermelh"
                + "|nonwhite=não branc|nonblack=não pret|non-black=não pret|nonred=não vermelh|multicolored=multicolorid|multicolor=multicolorid|monocolored=monocolorid"
                + "|enchanted=encantad|unenchanted=não encantad|blocked=bloquead|unblocked=não bloquead|equipped=equipad|historic=históric|modified=modificad");
        both("blue=azul/azuis|green=verde/verdes|nonblue=não azul/não azuis|nongreen=não verde/não verdes|colorless=incolor/incolores|attacking=atacante/atacantes"
                + "|nonattacking=não atacante/não atacantes|snow=da neve/da neve|nonsnow=que não seja da neve/que não sejam da neve|face-down=com a face para baixo/com a face para baixo"
                + "|face-up=com a face para cima/com a face para cima|double-faced=de duas faces/de duas faces|1/1=1\\/1/1\\/1");
        ADJECTIVES.put("blocking", new Adjective("bloqueador", "bloqueadores", "bloqueadora", "bloqueadoras"));
        ADJECTIVES.put("nonblocking", new Adjective("não bloqueador", "não bloqueadores", "não bloqueadora", "não bloqueadoras"));
        endings();
        purposes();
    }

    private static void nouns(final String list) {
        for (final String entry : list.split("\\|")) {
            final String[] sides = entry.split("=");
            final boolean feminine = sides[1].startsWith("*");
            final String[] forms = (feminine ? sides[1].substring(1) : sides[1]).split("/");
            NOUNS.put(sides[0].toLowerCase(Locale.ROOT), new Noun(forms[0], forms.length > 1 ? forms[1] : forms[0] + "s", feminine));
        }
    }

    private static void adjectives(final String list) {
        for (final String entry : list.split("\\|")) {
            final String[] sides = entry.split("=");
            ADJECTIVES.put(sides[0], Adjective.ending(sides[1]));
        }
    }

    private static void both(final String list) {
        for (final String entry : list.split("\\|")) {
            final String[] sides = entry.split("=");
            final String[] forms = sides[1].split("(?<!\\\\)/");
            ADJECTIVES.put(sides[0], Adjective.same(forms[0].replace("\\", ""), forms[1].replace("\\", "")));
        }
    }

    /** What follows the noun. An @ takes the noun's gender and number, and [one|many] its number. */
    private static void endings() {
        final String[] list = {
                "you control=que você controla", "that you control=que você controla", "you don't control=que você não controla",
                "an opponent controls=que um oponente controla", "opponent controls=que um oponente controla", "your opponent controls=que seu oponente controla",
                "your opponents control=que seus oponentes controlam", "defending player controls=que o jogador defensor controla",
                "damaged player controls=que o jogador que sofreu o dano controla", "that player controls=que aquele jogador controla",
                "that damaged player controls=que o jogador que sofreu o dano controla", "that opponent controls=que aquele oponente controla",
                "this player controls=que este jogador controla", "target player controls=que o jogador alvo controla", "targeted player controls=que o jogador alvo controla",
                "each opponent controls=que cada oponente controla", "that each opponent controls=que cada oponente controla", "each player controls=que cada jogador controla",
                "each other player controls=que cada outro jogador controla", "a player controls=que um jogador controla", "they control=que ele controla",
                "that they control=que ele controla", "your team controls=que sua equipe controla", "you own=de que você é dono", "you both own and control=de que você é dono e controla",
                "you own and control=de que você é dono e controla", "you own or control=de que você é dono ou controla", "this player owns=de que este jogador é dono",
                "targeted player owns=de que o jogador alvo é dono", "in your graveyard=no seu cemitério", "from your graveyard=do seu cemitério", "in a graveyard=em um cemitério",
                "from a graveyard=de um cemitério", "in graveyards=em cemitérios", "from graveyards=de cemitérios", "from any graveyard=de qualquer cemitério",
                "in a single graveyard=em um único cemitério", "from a single graveyard=de um único cemitério", "in an opponent's graveyard=no cemitério de um oponente",
                "from an opponent's graveyard=do cemitério de um oponente", "in opponent's graveyard=no cemitério de um oponente", "in your opponent's graveyard=no cemitério do seu oponente",
                "from your opponents' graveyards=dos cemitérios dos seus oponentes", "in each opponent's graveyard=no cemitério de cada oponente",
                "in that player's graveyard=no cemitério daquele jogador", "in this player's graveyard=no cemitério deste jogador",
                "in targeted player's graveyard=no cemitério do jogador alvo", "in defending player's graveyard=no cemitério do jogador defensor",
                "from defending player's graveyard=do cemitério do jogador defensor", "from the defending player's graveyard=do cemitério do jogador defensor",
                "from the damaged player's graveyard=do cemitério do jogador que sofreu o dano", "in your hand=na sua mão", "from your hand=da sua mão",
                "in your hand or graveyard=na sua mão ou no seu cemitério", "in exile=no exílio", "on the battlefield=no campo de batalha",
                "with flying=com voar", "without flying=sem voar", "with defender=com defensor", "with first strike=com iniciativa", "with trample=com atropelar", "with haste=com ímpeto",
                "with trample or haste=com atropelar ou ímpeto", "with shadow=com sombra", "with horsemanship=com equitação", "without horsemanship=sem equitação",
                "with islandwalk=com travessia de ilhas", "with morph=com metamorfose", "without first strike, double strike, or vigilance=sem iniciativa, golpe duplo nem vigilância",
                "without unearth=sem desenterrar", "with a cycling ability=com uma habilidade de reciclar", "with cycling abilities=com habilidades de reciclar",
                "with a kicker ability=com uma habilidade de reforçar", "with a +1/+1 counter on it=com um marcador +1/+1", "with a +1/+1 counter=com um marcador +1/+1",
                "with a -1/-1 counter on it=com um marcador -1/-1", "that has a -1/-1 counter on it=com um marcador -1/-1", "with a counter on it=com um marcador",
                "with counters=com marcadores", "with no counters on it=sem marcadores", "with a stun counter on it=com um marcador de atordoamento",
                "with a bounty counter on it=com um marcador de recompensa", "with a memory counter on it=com um marcador de memória", "without a blaze counter=sem marcador de chama",
                "with a name sticker on it=com um adesivo de nome", "with an art sticker on it=com um adesivo de arte", "with a sticker on it=com um adesivo",
                "with a single target=com um único alvo", "with one or more targets=com um ou mais alvos", "with X in its mana cost=com X no custo de mana",
                "with power equal or less=com poder igual ou menor", "with greater power=com poder maior", "with less or equal power=com poder menor ou igual",
                "with equal or lesser power=com poder menor ou igual", "with lesser power=com poder menor", "with equal or lesser mana value=com valor de mana menor ou igual",
                "with less or equal mana value=com valor de mana menor ou igual", "with lesser mana value=com valor de mana menor", "with the same mana value=com o mesmo valor de mana",
                "with the greatest power=com o maior poder", "with the highest mana value=com o maior valor de mana", "of the chosen type=do tipo escolhido", "with the chosen type=do tipo escolhido",
                "of the chosen creature type=do tipo de criatura escolhido", "of the chosen color=da cor escolhida", "of this type=deste tipo", "with the same name=com o mesmo nome",
                "with activated abilities=com habilidades ativadas", "your opponents own=de que seus oponentes são donos", "an opponent owns=de que um oponente é dono", "attacking you=que [está|estão] atacando você", "that's attacking you=que está atacando você", "that's attacking you or a planeswalker you control=que está atacando você ou um planeswalker que você controla",
                "that's attacking that player=que está atacando aquele jogador", "attacking that player=que [está|estão] atacando aquele jogador", "that is attacking=que está atacando", "that's attacking alone=que está atacando sozinh@",
                "that's attacking or blocking=que está atacando ou bloqueando", "that attacked this turn=que atacou neste turno", "that attacked you this turn=que atacou você neste turno",
                "that blocked this turn=que bloqueou neste turno", "that's blocking a creature you control=que está bloqueando uma criatura que você controla",
                "that isn't enchanted=que não está encantad@", "that isn't a commander=que não seja comandante", "that isn't a Dragon=que não seja Dragão", "that isn't a Dinosaur=que não seja Dinossauro",
                "that was dealt damage this turn=que [sofreu|sofreram] dano neste turno", "that dealt damage this turn=que causou dano neste turno", "that dealt damage to you this turn=que causou dano a você neste turno",
                "that dealt combat damage to a player=que causou dano de combate a um jogador", "that entered this turn=que [entrou|entraram] neste turno",
                "that entered the battlefield this turn=que [entrou|entraram] no campo de batalha neste turno", "that crewed it this turn=que [o tripulou|o tripularam] neste turno", "that saddled it this turn=que a selou neste turno",
                "that was put there from the battlefield this turn=colocad@ ali do campo de batalha neste turno", "that were put there from the battlefield this turn=colocad@ ali do campo de batalha neste turno",
                "that was put there this turn=colocad@ ali neste turno", "that was put there from anywhere this turn=colocad@ ali de qualquer lugar neste turno", "that was milled this turn=triturad@ neste turno",
                "milled this way=triturad@ desta forma", "tapped this way=virad@ desta forma", "exiled this way=exilad@ desta forma", "you discarded this way=descartad@ por você desta forma", "you may play it this turn=que você poderá jogar neste turno",
                "from among the milled cards=entre os cards triturados", "from among them=entre eles", "that's one or more colors=de uma ou mais cores", "that's red or green=vermelh@ ou verde",
                "that's white or blue=branc@ ou azul", "that’s blue or red=azul ou vermelh@", "that's red or white=vermelh@ ou branc@", "that share a creature type=que compartilham um tipo de criatura",
                "that share a permanent type=que compartilham um tipo de permanente", "that shares one of those types=que compartilhe um daqueles tipos", "controlled by the same player=controlad@ pelo mesmo jogador",
                "controlled by the same opponent=controlad@ pelo mesmo oponente", "controlled by that player=controlad@ por aquele jogador", "controlled by the chosen player=controlad@ pelo jogador escolhido",
                "controlled by the player to your left=controlad@ pelo jogador à sua esquerda", "controlled by the opponent to your left=controlad@ pelo oponente à sua esquerda",
                "attached to a creature=anexad@ a uma criatura", "attached to a creature you control=anexad@ a uma criatura que você controla", "attached to a land=anexad@ a um terreno",
                "attached to a permanent=anexad@ a uma permanente", "attached to you=anexad@ a você", "attached to the targeted creature=anexad@ à criatura alvo", "attached to the creature=anexad@ à criatura",
                "blocking this creature=que [está|estão] bloqueando esta criatura", "exiled with this creature=exilad@ com esta criatura", "other than this creature=diferente desta criatura",
                "other than that creature=diferente daquela criatura", "other than enchanted creature=diferente da criatura encantada", "other than a basic land=que não seja um terreno básico",
                "other than a basic land card=que não seja um card de terreno básico", "other than the token's controller=que não seja o controlador da ficha", "blocking equipped creature=que está bloqueando a criatura equipada",
                "with flashback=com recapitular", "with warp=com distorção", "with disturb=com perturbar", "that has an adventure=que tenha uma aventura", "that targets you=que tenha você como alvo",
                "cast from a graveyard=conjurad@ de um cemitério", "from an artifact source=de uma fonte artefato", "from an enchantment source=de uma fonte encantamento", "from a creature source=de uma fonte criatura",
                "from a noncreature source=de uma fonte que não seja criatura", "from a colorless source=de uma fonte incolor", "from an artifact or enchantment source=de uma fonte artefato ou encantamento",
                "with equal toughness=com resistência igual", "with different names=com nomes diferentes", "that can't block this creature this turn=que não poderá bloquear esta criatura neste turno",
                "that must block this creature this turn=que deverá bloquear esta criatura neste turno", "to redirect the damage to=para onde redirecionar o dano", "to redirect damage to=para onde redirecionar o dano",
                "to redirect prevented damage to=para onde redirecionar o dano prevenido", "to redirect the damage from=de onde redirecionar o dano", "to redirect damage from=de onde redirecionar o dano",
                "to distribute damage to=para distribuir o dano", "to distribute counters to=para distribuir os marcadores", "to distribute +1/+1 counters to=para distribuir os marcadores +1/+1",
                "to distribute charge counters to=para distribuir os marcadores de carga", "to prevent damage to=para prevenir o dano", "to prevent damage from=para prevenir o dano que causaria",
                "to prevent damage dealt to=para prevenir o dano que sofreria", "to deal damage to=para sofrer o dano", "to deal the damage to=para sofrer o dano", "to deal prevented damage to=para sofrer o dano prevenido",
                "to damage=para sofrer o dano", "to gain control of=para ganhar o controle", "to give control to=para ganhar o controle", "to give damage=para sofrer o dano", "to exile=para exilar", "to copy=para copiar",
                "to copy until end of turn=para copiar até o final do turno", "to tap=para virar", "to untap=para desvirar", "to tap or untap=para virar ou desvirar", "to destroy=para destruir", "to sacrifice=para sacrificar",
                "to be sacrificed=para ser sacrificad@", "to bounce=para devolver à mão", "to block=para bloquear", "to attack=para atacar", "to fight=para lutar", "to reveal=para revelar", "to keep=para manter", "to mill=para triturar",
                "to detain=para deter", "to return=para devolver", "to return to hand=para devolver à mão", "to return to your hand=para devolver à sua mão", "to return to owner's hand=para devolver à mão do dono",
                "to return to its owner's hand=para devolver à mão do dono", "to return to the battlefield=para devolver ao campo de batalha", "to put onto the battlefield=para colocar no campo de batalha",
                "to put on the battlefield=para colocar no campo de batalha", "to put onto the battlefield tapped=para colocar virad@ no campo de batalha", "to put on the battlefield under your control=para colocar no campo de batalha sob seu controle",
                "to put into your hand=para colocar na sua mão", "to put into your graveyard=para colocar no seu cemitério", "to put into that player's hand=para colocar na mão daquele jogador",
                "to put on top of your library=para colocar no topo do seu grimório", "to put on top of owner's library=para colocar no topo do grimório do dono", "to put a +1/+1 counter=para colocar um marcador +1/+1",
                "to put counters=para colocar marcadores", "to put counters on=para colocar marcadores", "to put two +1/+1 counters on=para colocar dois marcadores +1/+1", "to get counters=para receber os marcadores",
                "to remove counters=para remover marcadores", "to move counters=para mover marcadores", "to move counter to=para onde mover o marcador", "to move +1/+1 counters=para mover marcadores +1/+1",
                "to draw a card=para comprar um card", "to draw three cards=para comprar três cards", "to draw a card and lose 1 life=para comprar um card e perder 1 ponto de vida",
                "to draw two cards, then discard two cards=para comprar dois cards e depois descartar dois", "to gain life=para ganhar vida", "to lose life=para perder vida", "to discard their hand=para descartar a mão",
                "to reveal their hand=para revelar a mão", "to look at their hand=para olhar a mão dele", "to take an extra turn=para ter um turno extra", "to attach it to=a quem anexar", "to make colorless=para tornar incolor",
                "to become a copy=para se tornar uma cópia", "to change the color of=para mudar a cor", "to exchange life totals with=para trocar os totais de vida", "to create a Treasure token=para criar uma ficha de Tesouro",
                "to create two Treasure tokens=para criar duas fichas de Tesouro", "to shuffle graveyard into library=para embaralhar o cemitério no grimório", "to exile their graveyards=para exilar o cemitério"};
        for (final String entry : list) {
            final int equals = entry.indexOf('=');
            ENDINGS.put(entry.substring(0, equals), entry.substring(equals + 1));
        }
    }

    private static final Map<String, String> KEYWORDS = Map.ofEntries(Map.entry("flying", "voar"), Map.entry("first strike", "iniciativa"), Map.entry("double strike", "golpe duplo"),
            Map.entry("deathtouch", "toque mortífero"), Map.entry("vigilance", "vigilância"), Map.entry("trample", "atropelar"), Map.entry("lifelink", "vínculo com a vida"), Map.entry("shadow", "sombra"),
            Map.entry("intimidate", "intimidar"), Map.entry("fear", "medo"), Map.entry("haste", "ímpeto"), Map.entry("reach", "alcance"));

    private static final String NAME = "((?:[A-Z][\\w'’,-]*)(?: (?:of|the|[A-Z][\\w'’,-]*))*)";

    /** Endings with a part of their own: {1} and {2} are put where they stand in the English. */
    private static void purposes() {
        final String power = "([+-][\\dX]+/[+-][\\dX]+)";
        PURPOSES.put(Pattern.compile("to get " + power), "para receber {1}");
        PURPOSES.put(Pattern.compile("to get " + power + " and ([a-z ]+)"), "para receber {1} e {2}");
        PURPOSES.put(Pattern.compile("to gain ([A-Za-z ]+)"), "para ganhar {1}");
        PURPOSES.put(Pattern.compile("to (?:lose|gain) (\\d+) life"), "life");
        PURPOSES.put(Pattern.compile("(?:to be dealt|to deal) (\\d+) damage(?: to)?"), "para sofrer {1} de dano");
        PURPOSES.put(Pattern.compile("for (\\d+) damage"), "para sofrer {1} de dano");
        PURPOSES.put(Pattern.compile("\\(((?:" + power.replace("(", "(?:") + ")|\\d+)\\)"), "({1})");
        PURPOSES.put(Pattern.compile("\\((\\d+) damage\\)"), "({1} de dano)");
        PURPOSES.put(Pattern.compile("with (?:power|toughness|mana value|converted mana cost|cmc|power or toughness|total mana value|total power) (?:\\d+|X)(?: or (?:less|greater))?"), "measure");
        PURPOSES.put(Pattern.compile("exiled with " + NAME), "exilad@ com {1}");
        PURPOSES.put(Pattern.compile("(?:that's )?blocking " + NAME), "que está bloqueando {1}");
        PURPOSES.put(Pattern.compile("blocking or blocked by " + NAME), "que bloqueia ou foi bloquead@ por {1}");
        PURPOSES.put(Pattern.compile("blocked by " + NAME), "bloquead@ por {1}");
        PURPOSES.put(Pattern.compile("other than " + NAME), "diferente de {1}");
        PURPOSES.put(Pattern.compile("attached to " + NAME), "anexad@ a {1}");
        PURPOSES.put(Pattern.compile("named " + NAME), "com o nome {1}");
        PURPOSES.put(Pattern.compile("to attach " + NAME + " to"), "para anexar {1}");
        PURPOSES.put(Pattern.compile("with power less than " + NAME + "'s(?: power)?"), "com poder menor que o de {1}");
        PURPOSES.put(Pattern.compile("with power less than or equal to " + NAME + "'s power"), "com poder menor ou igual ao de {1}");
        PURPOSES.put(Pattern.compile("with mana value less than or equal to " + NAME + "'s power"), "com valor de mana menor ou igual ao poder de {1}");
    }

    private static final Pattern MEASURE = Pattern.compile("with (.+?) (\\d+|X)(?: or (less|greater))?");
    private static final Pattern LIFE = Pattern.compile("to (lose|gain) (\\d+) life");

    static String translate(final String prompt) {
        final Matcher m = OPENING.matcher(prompt.trim());
        if (!m.matches()) {
            return prompt;
        }
        final boolean may = m.group(3) != null;
        final String verb = m.group(5) == null ? null : m.group(5).toLowerCase(Locale.ROOT);
        // Without a verb it is only a prompt when it is about a target
        if (verb == null && (may || !m.group(6).matches("(?i)(?:up to one )?target .*"))) {
            return prompt;
        }
        final String what = chosen(m.group(6));
        if (what == null) {
            return prompt;
        }
        final StringBuilder text = new StringBuilder();
        if (m.group(1) != null) {
            text.append("para cada ").append("player".equalsIgnoreCase(m.group(2)) ? "jogador" : "oponente").append(", ");
        }
        text.append(may ? "você pode " + VERBS.get(verb) : verb == null ? "escolha" : ORDERS.get(verb));
        text.append(m.group(4) == null ? "" : " em segredo").append(' ').append(what);
        return text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
    }

    /** What a cost asks for ("another creature"). A description with an unknown part is left as it is. */
    static String describe(final String text) {
        final String plain = text.trim().replaceFirst("^an other ", "another ").replaceFirst("\\(s\\)$", "s").replace(" or a ", " or ").replace(" or an ", " or ")
                .replace(" Control", " control");
        final String[] words = plain.split(" ");
        final Noun noun = words.length == 2 ? noun(words[1]) : null;
        if (noun != null && words[0].matches("this|that")) {
            return ("this".equals(words[0]) ? noun.feminine ? "esta " : "este " : noun.feminine ? "aquela " : "aquele ") + noun.one;
        }
        // The costs that ask for a card of some kind may name the kind alone
        final Adjective adjective = words.length == 1 ? ADJECTIVES.get(plain) : null;
        final String what = adjective != null ? "um card " + adjective.he : chosen(plain);
        return what == null ? text : what;
    }

    private static final Pattern ANY = Pattern.compile("(?:target )?any (other )?(?:target|other)(s)?(?: (.*))?", Pattern.CASE_INSENSITIVE);

    /** The card type or creature type in Portuguese, or null when it is not a known one. */
    static String type(final String word) {
        final Noun noun = NOUNS.get(word.toLowerCase(Locale.ROOT));
        return noun == null ? null : noun.one;
    }

    private static final List<String> MAIN_TYPES = List.of("creature", "land", "artifact", "enchantment");
    private static final Map<String, String> CARD_TYPES = Map.ofEntries(Map.entry("instant", "Mágica Instantânea"), Map.entry("sorcery", "Feitiço"), Map.entry("planeswalker", "Planeswalker"),
            Map.entry("battle", "Batalha"), Map.entry("plane", "Plano"), Map.entry("phenomenon", "Fenômeno"), Map.entry("scheme", "Ardil"), Map.entry("vanguard", "Vanguarda"),
            Map.entry("conspiracy", "Conspiração"), Map.entry("dungeon", "Masmorra"), Map.entry("emblem", "Emblema"), Map.entry("effect", "Efeito"), Map.entry("token", "Ficha"),
            Map.entry("artifact", "Artefato"), Map.entry("enchantment", "Encantamento"), Map.entry("creature", "Criatura"), Map.entry("land", "Terreno"));

    /** A card's type line as it is printed: "Legendary Artifact Creature - Golem" is "Criatura Artefato Lendária — Golem". An unknown word stays as it is. */
    static String typeLine(final String line) {
        final String[] halves = line.split(" [-—] ", 2);
        final List<String> types = new ArrayList<>();
        final List<String> supertypes = new ArrayList<>();
        for (final String word : halves[0].trim().split(" +")) {
            (CARD_TYPES.containsKey(word.toLowerCase(Locale.ROOT)) ? types : supertypes).add(word.toLowerCase(Locale.ROOT));
        }
        types.sort(Comparator.comparingInt(t -> MAIN_TYPES.contains(t) ? MAIN_TYPES.indexOf(t) : MAIN_TYPES.size()));
        final boolean she = !types.isEmpty() && types.get(0).matches("creature|instant|battle|conspiracy|dungeon|token");
        final StringBuilder out = new StringBuilder();
        for (final String type : types) {
            out.append(out.isEmpty() ? "" : " ").append(CARD_TYPES.get(type));
        }
        for (final String supertype : supertypes) {
            out.append(out.isEmpty() ? "" : " ").append(switch (supertype) {
                case "legendary" -> she ? "Lendária" : "Lendário";
                case "basic" -> she ? "Básica" : "Básico";
                case "snow" -> "da Neve";
                case "world" -> "Mundial";
                case "ongoing" -> she ? "Contínua" : "Contínuo";
                case "kindred", "tribal" -> "Tribal";
                case "elite" -> "Elite";
                case "host" -> she ? "Hospedeira" : "Hospedeiro";
                default -> supertype.isEmpty() ? "" : supertype.substring(0, 1).toUpperCase(Locale.ROOT) + supertype.substring(1);
            });
        }
        if (halves.length > 1 && !halves[1].isBlank()) {
            out.append(" — ").append(halves[1].startsWith("(") ? "(Todos)" : subtypes(halves[1].trim()));
        }
        return out.toString();
    }

    private static String subtypes(final String words) {
        final StringBuilder out = new StringBuilder();
        for (final String word : words.replace("Time Lord", "Time_Lord").split(" +")) {
            final String type = "Time_Lord".equals(word) ? "Senhor do Tempo" : type(word);
            out.append(out.isEmpty() ? "" : " ").append(type == null ? word : type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1));
        }
        return out.toString();
    }

    /** The same in the plural. A type that is not known stays as it is. */
    static String types(final String word) {
        final Noun noun = NOUNS.get(word.toLowerCase(Locale.ROOT));
        return noun == null ? word : noun.many;
    }

    /** A colour or another adjective, in the form that goes with the noun. Null when it is not a known one. */
    static String adjective(final String word, final boolean feminine, final boolean many) {
        final Adjective adjective = ADJECTIVES.get(word.toLowerCase(Locale.ROOT));
        return adjective == null ? null : adjective.of(feminine, many);
    }

    /** How many and of what. Null when a part is unknown. */
    static String chosen(final String text) {
        final Matcher any = ANY.matcher(text);
        if (any.matches()) {
            final String ending = any.group(3) == null ? "" : ending(any.group(3), false, any.group(2) != null);
            return ending == null ? null : ((any.group(2) != null ? "quaisquer alvos " : any.group(1) != null || text.endsWith("any other") ? "qualquer outro alvo " : "qualquer alvo ") + ending).trim();
        }
        final Matcher m = COUNT.matcher(" " + text);
        if (!m.matches() || m.group(5) == null && !m.group(4).contains("targets")) {
            return null;
        }
        final String first = m.group(1) == null ? "" : m.group(1).toLowerCase(Locale.ROOT);
        final String words = m.group(4).toLowerCase(Locale.ROOT);
        final String number = m.group(3) != null ? m.group(3).toLowerCase(Locale.ROOT) : COUNTS.containsKey(first) ? first : null;
        final boolean targeted = words.contains("target");
        final boolean other = "another".equals(first) || words.contains("other");
        final boolean upTo = m.group(2) != null || "up to".equals(first);
        if (upTo && number == null) {
            return null;
        }
        final boolean many = number != null && !"one".equals(number) || first.startsWith("any") || first.endsWith("many") || first.startsWith("one ") || first.startsWith("one,");
        final Phrase phrase = m.group(5) == null ? new Phrase("alvos", false, true) : phrase(m.group(5), targeted, many);
        if (phrase == null) {
            return null;
        }
        final boolean she = phrase.feminine;
        final String count;
        if (first.startsWith("any")) {
            count = "qualquer número de " + (other ? she ? "outras " : "outros " : "");
        } else if (first.endsWith("many")) {
            count = "até essa quantidade de " + (other ? she ? "outras " : "outros " : "");
        } else if (first.startsWith("one or") || first.startsWith("one,")) {
            count = she ? first.contains("three") ? "uma, duas ou três " : "uma ou duas " : first.contains("three") ? "um, dois ou três " : "um ou dois ";
        } else if (number != null) {
            final String word = COUNTS.get(number);
            count = (upTo ? "até " : "") + (she ? word.replace("um", "uma").replace("dois", "duas") : word) + " " + (!other ? "" : (she ? "outra" : "outro") + (many ? "s " : " "));
        } else if (phrase.plural) {
            count = other ? she ? "outras " : "outros " : "";
        } else {
            count = other ? she ? "outra " : "outro " : she ? "uma " : "um ";
        }
        return count + phrase.text;
    }

    private record Phrase(String text, boolean feminine, boolean plural) {
    }

    /** One of the things that may be chosen, still in English: the words between two "or". */
    private record Part(List<String> words, String joined) {
    }

    /** What is chosen: one or more nouns with their adjectives, then whose or which. Null when a part is unknown. */
    private static Phrase phrase(final String what, final boolean targeted, final boolean many) {
        final String[] words = what.replaceAll("(?i)instant (?:and/or|or) sorcery( (?:card|spell)s?)?", "instantsorcery$1").replace("instantsorcery spell", "instantsorcery")
                .replaceAll("(?i)activated or triggered abilit(y|ies)", "activatedtriggered abilit$1").split(" ");
        // The longest known ending first, for "creature with flying you control" has two
        final List<String> endings = new ArrayList<>();
        int end = words.length;
        for (int from = 1; from < end; from++) {
            final String text = String.join(" ", List.of(words).subList(from, end)).replaceFirst(",$", "");
            if (ending(text, false, false) != null) {
                endings.add(0, text);
                end = from;
                from = 0;
            }
        }
        final List<Part> parts = parts(List.of(words).subList(0, end));
        if (parts == null) {
            return null;
        }
        final String head = parts.get(parts.size() - 1).words.get(parts.get(parts.size() - 1).words.size() - 1);
        final boolean plural = many || isPlural(head);
        final String text = nouns(parts, plural, targeted);
        if (text == null) {
            return null;
        }
        final List<String> firstWords = parts.get(0).words;
        final boolean feminine = (shared(parts) ? noun(head) : noun(firstWords.get(firstWords.size() - 1))).feminine;
        final StringBuilder out = new StringBuilder(text);
        for (final String ending : endings) {
            out.append(' ').append(ending(ending, feminine, plural));
        }
        return new Phrase(out.toString(), feminine, plural);
    }

    private static boolean isPlural(final String word) {
        return !word.equals(singular(word));
    }

    /** Splits at "or" and commas, except where these join adjectives, as in "attacking or blocking creature". */
    private static List<Part> parts(final List<String> words) {
        final List<Part> parts = new ArrayList<>();
        List<String> part = new ArrayList<>();
        String joined = "";
        for (int i = 0; i < words.size(); i++) {
            final String word = words.get(i);
            final boolean or = word.matches("or|and/or|and");
            final boolean comma = word.endsWith(",");
            if (!or) {
                part.add(comma ? word.substring(0, word.length() - 1) : word);
            }
            if (or || comma) {
                if (part.isEmpty()) {
                    joined = or ? word : joined;
                } else if (noun(part.get(part.size() - 1)) == null) {
                    // "legendary or Rat card" joins an adjective and a noun, which this does not handle
                    if (or && (i + 1 == words.size() || !describes(words.get(i + 1)))) {
                        return null;
                    }
                    if (comma && !isNegative(part.get(part.size() - 1)) || or) {
                        part.add("or");
                    }
                } else {
                    parts.add(new Part(part, joined));
                    part = new ArrayList<>();
                    joined = or ? word : ",";
                }
            }
        }
        if (part.isEmpty()) {
            return null;
        }
        parts.add(new Part(part, joined));
        for (final Part p : parts) {
            if (noun(p.words.get(p.words.size() - 1)) == null) {
                return null;
            }
        }
        return parts;
    }

    private static final Set<String> KINDED = Set.of("card", "spell", "token", "ability");

    /** Whether the last noun belongs to all, as the card in "artifact or creature card". */
    private static boolean shared(final List<Part> parts) {
        final List<String> last = parts.get(parts.size() - 1).words;
        if (parts.size() < 2 || last.size() < 2 || !KINDED.contains(singular(last.get(last.size() - 1).toLowerCase(Locale.ROOT)))) {
            return false;
        }
        for (final Part part : parts.subList(0, parts.size() - 1)) {
            if (KINDED.contains(singular(part.words.get(part.words.size() - 1).toLowerCase(Locale.ROOT)))) {
                return false;
            }
        }
        return true;
    }

    private static String nouns(final List<Part> parts, final boolean plural, final boolean targeted) {
        final StringBuilder text = new StringBuilder();
        final boolean shared = shared(parts);
        if (shared) {
            final Part last = parts.get(parts.size() - 1);
            final Noun head = noun(last.words.get(last.words.size() - 1));
            text.append(plural ? head.many : head.one).append(" de ");
        }
        for (int i = 0; i < parts.size(); i++) {
            final Part part = parts.get(i);
            final boolean end = i == parts.size() - 1;
            if (i > 0) {
                text.append(!end ? ", " : switch (part.joined) {
                    case "and/or" -> " e/ou ";
                    case "and" -> " e ";
                    default -> " ou ";
                });
            }
            final List<String> words = shared && end ? part.words.subList(0, part.words.size() - 1) : part.words;
            final String one = noun(words, plural && !shared, targeted && end);
            if (one == null) {
                return null;
            }
            text.append(one);
        }
        // "Vampire or Wizard creature card": the creature is said of both
        return text.toString().replaceAll("de (\\p{Lu}[\\p{L}-]+(?:, \\p{Lu}[\\p{L}-]+)*) ou criatura (?=\\p{Lu})", "de criatura $1 ou ");
    }

    /** One noun with what describes it. The "alvo" stands before a clause such as "que não seja terreno". */
    private static String noun(final List<String> words, final boolean plural, final boolean targeted) {
        final Noun head = words.isEmpty() ? null : noun(words.get(words.size() - 1));
        if (head == null) {
            return null;
        }
        final boolean of = Set.of("card", "mágica", "ficha").contains(head.one);
        final StringBuilder kind = new StringBuilder();
        Noun described = head;
        boolean many = plural;
        // The kind next to the noun comes first: "Vampire creature card" is a "card de criatura Vampiro"
        for (int i = words.size() - 2; i >= 0; i--) {
            final Noun noun = noun(words.get(i));
            if (noun != null) {
                if (kind.length() == 0 && of) {
                    kind.append(" de");
                    described = noun;
                    many = false;
                }
                kind.append(' ').append(many && described != head ? noun.many : noun.one);
            }
        }
        final StringBuilder adjectives = new StringBuilder();
        final StringBuilder clauses = new StringBuilder();
        final List<String> not = new ArrayList<>();
        for (final String word : words.subList(0, words.size() - 1)) {
            final Adjective adjective = ADJECTIVES.get(word.toLowerCase(Locale.ROOT));
            if ("or".equals(word)) {
                adjectives.append(" ou");
            } else if ("activatedtriggered".equals(word)) {
                adjectives.append(plural ? " ativadas ou desencadeadas" : " ativada ou desencadeada");
            } else if ("activated".equals(word) || "triggered".equals(word)) {
                adjectives.append("activated".equals(word) ? " ativada" : " desencadeada").append(plural ? "s" : "");
            } else if (adjective != null && adjective.he.matches("(com|de|que) .*")) {
                clauses.append(' ').append(adjective.of(described.feminine, many));
            } else if (adjective != null) {
                adjectives.append(' ').append(adjective.of(described.feminine, many));
            } else if (isNegative(word)) {
                not.add(noun(negated(word)).one);
            } else if (noun(word) == null) {
                return null;
            }
        }
        final String text = (plural ? head.many : head.one) + kind + adjectives.toString().replaceAll("( ou)+$", "").replace(" ou ou", " ou") + (targeted ? " alvo" : "") + clauses;
        return not.isEmpty() ? text : text + (many ? " que não sejam " : " que não seja ") + String.join(" nem ", not);
    }

    private static boolean describes(final String word) {
        return ADJECTIVES.containsKey(word.replace(",", "").toLowerCase(Locale.ROOT)) || isNegative(word.replace(",", ""));
    }

    private static String negated(final String word) {
        return word.toLowerCase(Locale.ROOT).replaceFirst("^non-?", "");
    }

    /** Whether it is a "nonland" or a "non-Human". */
    private static boolean isNegative(final String word) {
        return word.toLowerCase(Locale.ROOT).startsWith("non") && !ADJECTIVES.containsKey(word.toLowerCase(Locale.ROOT)) && NOUNS.containsKey(negated(word));
    }

    private static String ending(final String text, final boolean feminine, final boolean many) {
        String found = ENDINGS.get(text);
        if (found == null) {
            for (final Map.Entry<Pattern, String> purpose : PURPOSES.entrySet()) {
                final Matcher m = purpose.getKey().matcher(text);
                if (found == null && m.matches()) {
                    found = filled(purpose.getValue(), m, text);
                }
            }
        }
        if (found == null) {
            return null;
        }
        return found.replaceAll("\\[([^|]*)\\|([^\\]]*)\\]", many ? "$2" : "$1").replace("@", (feminine ? "a" : "o") + (many ? "s" : ""));
    }

    private static String filled(final String translated, final Matcher m, final String text) {
        if ("measure".equals(translated)) {
            final Matcher measure = MEASURE.matcher(text);
            if (!measure.matches()) {
                return null;
            }
            final String what = switch (measure.group(1)) {
                case "power" -> "poder ";
                case "toughness" -> "resistência ";
                case "power or toughness" -> "poder ou resistência ";
                case "total mana value" -> "valor de mana total ";
                case "total power" -> "poder total ";
                default -> "valor de mana ";
            };
            return "com " + what + measure.group(2) + (measure.group(3) == null ? "" : "less".equals(measure.group(3)) ? " ou menos" : " ou mais");
        }
        if ("life".equals(translated)) {
            final Matcher life = LIFE.matcher(text);
            return life.matches() ? "para " + ("lose".equals(life.group(1)) ? "perder " : "ganhar ") + life.group(2) + ("1".equals(life.group(2)) ? " ponto" : " pontos") + " de vida" : null;
        }
        String out = translated;
        for (int i = 1; i <= m.groupCount(); i++) {
            final String part = m.group(i);
            final boolean keyword = part.matches("[A-Za-z ]+") && (translated.startsWith("para ganhar") || i == 2);
            if (keyword && !KEYWORDS.containsKey(part.toLowerCase(Locale.ROOT))) {
                return null;
            }
            out = out.replace("{" + i + "}", keyword ? KEYWORDS.get(part.toLowerCase(Locale.ROOT)) : part);
        }
        return out;
    }

    private static Noun noun(final String word) {
        final String lower = word.toLowerCase(Locale.ROOT);
        return NOUNS.containsKey(lower) ? NOUNS.get(lower) : NOUNS.get(singular(lower));
    }

    private static String singular(final String word) {
        final String lower = word.toLowerCase(Locale.ROOT);
        if (NOUNS.containsKey(lower)) {
            return word;
        }
        return word.endsWith("ies") ? NOUNS.containsKey(lower.substring(0, lower.length() - 1)) ? word.substring(0, word.length() - 1) : word.substring(0, word.length() - 3) + "y" : word.endsWith("lves") ? word.substring(0, word.length() - 3) + "f"
                : word.endsWith("s") ? word.substring(0, word.length() - 1) : word;
    }
}
