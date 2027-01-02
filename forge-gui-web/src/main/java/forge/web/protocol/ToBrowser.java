package forge.web.protocol;

import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import forge.MulliganDefs.MulliganRule;
import forge.card.CardRarity;
import forge.card.DraftOptions.DoublePick;
import forge.deck.CommanderBracketCalculator;
import forge.deck.CommanderOptions;
import forge.deck.DeckSection;
import forge.game.GameEntityView;
import forge.game.GameFormat.FormatType;
import forge.game.GameLogEntry;
import forge.game.GameLogVerbosity;
import forge.game.GameType;
import forge.game.card.CardView;
import forge.game.phase.PhaseType;
import forge.game.player.PlayerView;
import forge.game.zone.ZoneType;
import forge.gamemodes.match.DeclineScope;
import forge.gamemodes.match.LobbySlotType;
import forge.gamemodes.net.EventPhase;
import forge.gamemodes.net.EventFormat;
import forge.player.AutoYieldStore.TriggerDecision;
import forge.web.protocol.FromBrowser.DeckQueryKind;
import forge.web.protocol.MessageJson.Event;
import forge.web.protocol.MessageJson.Message;
import forge.web.protocol.MessageJson.Nullable;
import forge.web.protocol.MessageJson.Request;
import forge.web.protocol.MessageJson.Ts;

import java.util.List;
import java.util.Map;

/** Every message the server sends the browser, as records. The build generates src/main/ts/protocol.gen.ts from this file, so a changed record fails the build wherever the browser reads it. */
public final class ToBrowser {
    private ToBrowser() {
    }

    /** A pointer to an object in the game's table, by its delta key. MessageJson writes a CardView or PlayerView in this form. */
    public record Ref(int ref) {
    }

    /** The page the browser shows: the start page, a seat being taken, match setup, the Limited pages, or a match. */
    public enum Screen { menu, opening, setup, event, playing, gauntlet, puzzle, quest, conquest, rogue }

    /**
     * eventKind is set on the event screen.
     * hostPassword says the host's seat needs the password from this browser.
     * host says this browser may open tables and game modes: it holds the host's seat (main) or has a room of its own (Forja-Mágica).
     * keepsDecks says its decks are saved on the server, not in the browser.
     * account is the account this browser is logged in to (Forja-Mágica), and manageAccounts says it may manage the accounts.
     */
    @Message("hello")
    public record Hello(Screen screen, boolean spectating, boolean host,
            boolean canClaimHost, boolean hostPassword, boolean networked, @Nullable String playerName, List<Integer> avatars, List<Integer> sleeves, int avatarCount,
            int sleeveCount, List<SavedSleeveArt> sleeveArt, @Nullable String eventPool, int sealedPools,
            @Nullable EventFormat eventKind, boolean drafting, int draftPools,
            @Nullable String version, ServerSettings settings, int session, @Nullable QuestMatch questMatch,
            @Nullable String account, boolean manageAccounts, boolean main, boolean keepsDecks) {
    }

    /**
     * The accounts (Forja-Mágica), for the browser that manages them. you marks the account this browser is logged in to. created is
     * in milliseconds since 1970.
     */
    @Message("accounts")
    public record AccountList(List<AccountRow> accounts) {
    }

    public record AccountRow(String name, boolean admin, long created, boolean you) {
    }

    /**
     * The account's collection (Forja-Mágica): how many cards it owns (counting copies) and how many different ones, its unopened packs,
     * and the decks of its collection folder.
     */
    @Message("collection")
    public record CollectionPage(String account, int cards, int unique, List<PackRow> packs, List<CollectionDeckRow> decks,
            List<StarterRow> starters, boolean editable, List<String> friends, List<TradeRow> trades) {
    }

    /** Unopened packs of one kind. kind identifies it to the server, and name is what the page shows. */
    public record PackRow(String kind, String name, int count) {
    }

    /**
     * An open trade (Forja-Mágica). incoming is true when the other account offered it to this one. give is what the offering account
     * gives, with decks, and want what it asks for.
     */
    public record TradeRow(String id, boolean incoming, String other, List<TradeLineView> give, List<String> decks, List<TradeLineView> want) {
    }

    public record TradeLineView(String name, String set, int count) {
    }

    /** What a trade with another account can hold: this account's cards and collection decks, and the other account's cards. */
    @Message("tradeDraft")
    public record TradeDraft(String to, List<OwnedCard> mine, List<String> decks, List<OwnedCard> theirs) {
    }

    /** Copies of one printing an account owns. */
    public record OwnedCard(String name, String set, CardRarity rarity, int count, String image) {
    }

    /** A starting deck the account may still choose (Forja-Mágica): MTG Arena's deck of one colour. Empty once one was chosen. */
    public record StarterRow(String color, String name) {
    }

    /** A deck of the collection. size counts the main deck. */
    public record CollectionDeckRow(String name, int size) {
    }

    /** A pack just opened (Forja-Mágica): its cards in the pack's order, and the collection as it is now that they joined it. */
    @Message("packOpened")
    public record PackOpened(String name, List<OpenedCard> cards, CollectionPage collection) {
    }

    /**
     * The packs a match just paid the account (Forja-Mágica), shown on the result. tooShort is true when the match ended before its
     * games added up to minTurns turns, so it paid nothing. freeDeck is true when the seat's deck used cards the account does not own, which pays nothing either.
     */
    @Message("packReward")
    public record PackReward(List<PackRow> packs, int count, boolean won, boolean pvp, boolean tooShort, boolean freeDeck, int minTurns) {
    }

    /** A card of an opened pack. fresh is true when the account had no copy of the card before this pack. */
    public record OpenedCard(String name, String image, String edition, CardRarity rarity, boolean foil, boolean fresh) {
    }

    /** The match being played belongs to the quest (Forja-Mágica): one of its duels or challenges, or a match of its draft tournament. battle is a Planar Conquest battle. */
    public enum QuestMatch { duel, tournament, battle }

    public record SavedSleeveArt(String key, int offset) {
    }

    /** Everyone on this server who has set a name, for the panel that shows who is here. */
    @Message("presence")
    public record Presence(List<Person> people) {
    }

    public enum Doing { waiting, joining, table, playing, watching }

    /**
     * host marks whoever holds the host's seat. disconnected is true for a guest whose browser has disconnected while the guest holds a seat.
     * at names the owner of the table where a guest sits, and settled is true for a player with an account or a room, who cannot take over
     * another guest's seat (Forja-Mágica).
     */
    public record Person(String name, int avatar, Doing doing, boolean host, boolean disconnected,
            @Nullable String at, boolean settled) {
    }

    /** The tables that this server's players have open to others (Forja-Mágica). */
    @Message("openTables")
    public record OpenTables(List<OpenTable> tables) {
    }

    /** One open table: whose it is, whether its match has started, how many of its seats are free, and what it plays. */
    public record OpenTable(String owner, int avatar, boolean playing, int free, int seats, String format) {
    }

    @Message("error")
    public record ErrorMessage(String message) {
    }

    @Message("notice")
    public record Notice(@Nullable String title, @Nullable String message, boolean error) {
    }

    /** The auto-yields and trigger answers the player has set, and whether either kind is switched off. */
    @Message("autoDecisions")
    /** The remembered decisions, as YieldController keeps them: the abilities always yielded to, and each trigger's answer. */
    public record AutoDecisions(List<String> yields, Map<String, TriggerDecision> triggers, boolean yieldsOff, boolean triggersOff) {
    }

    /** A draw offer: who made it, whether it is still open, and whether this player still has to answer. The browser clears its offer when it closes. */
    @Message("drawOffer")
    public record DrawOffer(@Nullable PlayerView offerer, boolean open, boolean mine, boolean waitingOnMe) {
    }

    @Message("decks")
    public record Decks(GameType format, List<DeckSummary> decks, @Nullable String cardPool, @Nullable DeckGenOptions deckGen) {
    }

    /** How the host's generators build their decks, as desktop's lobby sets it. Sent only to the host, because these are the host's preferences. */
    public record DeckGenOptions(boolean singletons, boolean noArtifacts) {
    }

    /**
     * A deck in the finder. A generator's entry is only a name until it is picked, so it has no counts.
     * aiSkips counts the main deck's cards the AI will not play. It is left out when there are none.
     */
    public record DeckSummary(String key, String name, String source, String colors, @Nullable Boolean generated,
            @Nullable String note, @Nullable Integer main, @Nullable Integer sideboard, @Nullable String problem,
            @Nullable List<String> legalIn, @Nullable String formats, @Nullable String sleeveArt,
            @Nullable Integer sleeveOffset, @Nullable Boolean readOnly, @Nullable String sourceUrl,
            @Nullable Integer bracket, @Nullable Integer averageMana, @Nullable Boolean favourite,
            @Nullable Integer aiSkips) {
    }

    /** The keys of the listed decks that a card or set filter matches, for the query it answers. */
    @Message("deckMatches")
    public record DeckMatches(DeckQueryKind kind, String value, List<String> keys) {
    }

    @Message("deckDetails")
    public record DeckDetailsMessage(DeckDetails deck) {
    }

    /** aiSkips names the main deck's cards the AI will not play. It is left out when the AI plays them all. */
    public record DeckDetails(String key, String name, @Nullable String problem, String colors, DeckStats stats,
            List<EditorGroup> main, List<EditorCard> sideboard, @Nullable String sleeveArt, int sleeveOffset,
            @Nullable CommanderBracketCalculator.Result bracket, @Nullable List<String> aiSkips) {
    }

    /**
     * Forge's DeckStatistics for the main deck and commanders, as mobile shows them. total counts the commanders with the main deck.
     * curve counts the nonland cards by mana value, and its last entry holds that value and above. spells is the part of each entry
     * that is instants and sorceries. symbols counts the mana symbols in their costs as W, U, B, R, G and C.
     */
    public record DeckStats(int total, int main, int sideboard, int lands, float averageMana, List<Integer> curve, List<Integer> spells,
            List<TypeCount> types, List<Integer> symbols) {
    }

    public record TypeCount(String name, int count) {
    }

    /** Match setup. No table means no lobby is open. */
    @Message("lobby")
    public record LobbyMessage(@Nullable LobbyTable table) {
    }

    public record LobbyTable(boolean host, int mySeat, boolean shareable, GameType format,
            @Nullable String cardPool, List<Format> casualVariants, List<GameType> variantsOn,
            int maxSeats, int gamesPerMatch, List<Seat> seats, List<String> problems, boolean canStart,
            List<String> illegalDecks, boolean legalityEnforced, @Nullable LimitedTable limited, int maxBracket,
            List<String> overBracket, int teams, boolean fixedPairs, List<Integer> teamChoices, List<String> aiProfiles) {
    }

    /** A Limited table's event. */
    public record LimitedTable(EventFormat kind, @Nullable String product, int podSize, @Nullable DoublePick pickRule, int timer,
            @Nullable EventPhase phase, @Nullable String activeEventId, boolean eventDecksOnly, boolean started,
            List<PastEvent> pastEvents) {
    }

    /** An earlier event whose decks the host keeps: its kind, its product, when it was played (yyyy-MM-dd HH:mm), and the names of its decks, the AI players' included. */
    public record PastEvent(String id, EventFormat kind, String product, String date, List<String> decks) {
    }

    /** Every entry of the lobby's Format menu, in FormatChoices' order. The deck finder and editor offer the same entries. Sent each time a browser connects. */
    @Message("formats")
    public record Formats(List<Format> formats) {
    }

    /** Every edition, newest first, for the catalogue's set filter. The browser asks for it the first time that filter opens. */
    @Message("cardSets")
    public record CardSets(List<Edition> sets) {
    }

    /**
     * A format as the lobby offers it: the heading it is listed under, a description, and short facts about its deck and life.
     * heading is FormatChoices' heading, as desktop's Format menu shows it. pool is set for a legality format, which is played as Constructed with that card pool.
     * deckCards is the deck size a player builds to, or null when every deck is dealt. deckAtLeast means the deck may be larger.
     */
    public record Format(String id, String name, String heading, @Nullable FormatType pool, boolean commander, String desc, List<String> facts, @Nullable Integer deckCards,
            boolean deckAtLeast) {
    }

    /** sittingOut means the seat sits out the next match. aiProfile is how an AI seat plays. */
    public record Seat(@Nullable String name, LobbySlotType type, boolean mine, boolean mayEdit, boolean ready, int avatar,
            int sleeve, @Nullable String deck, @Nullable String deckName, int deckSize, String colors,
            @Nullable String problem, @Nullable String sleeveArt, int sleeveOffset, @Nullable String role,
            @Nullable SeatExtra planes, @Nullable SeatExtra schemes, @Nullable SeatExtra vanguard, boolean sittingOut,
            @Nullable String commander, @Nullable Integer bracket, @Nullable Integer team, List<CommanderChoice> commanderChoices,
            @Nullable String aiProfile) {
    }

    /** A commander that can lead a seat's deck, as desktop's lobby offers it. name is the leader's name, two joined by +. image is the first one's picture.
     *  kind says whether it is the deck's own, one its file suggests, or another card in the deck. chosen says whether it leads now. */
    public record CommanderChoice(String name, String image, CommanderOptions.Kind kind, boolean chosen) {
    }

    /** A planar deck, scheme deck or avatar a seat brings: its name, its size, a detail such as modifiers, and a problem. */
    public record SeatExtra(String label, int count, @Nullable String detail, @Nullable String problem) {
    }

    /** What a seat may choose for one extra section. An avatar choice includes its image and its two modifiers. A deck choice includes a few cards that picture it.
     * editable says this browser may change the saved planar deck itself. Otherwise its editor opens a copy. chosen is the key of the seat's choice, when this browser made it. */
    @Message("extraChoices")
    public record ExtraChoices(String section, int index, List<ExtraChoice> choices, @Nullable String chosen) {
    }

    public record ExtraChoice(String key, String label, @Nullable Integer count, @Nullable String problem,
            @Nullable String image, @Nullable Integer hand, @Nullable Integer life, List<ExtraCard> cards, boolean editable) {
    }

    public record ExtraCard(String name, String image) {
    }

    @Message("addresses")
    public record Addresses(List<Address> list) {
    }

    public record Address(String label, String url) {
    }

    /** A line with no sender is an announcement from netplay itself. earlier marks a line replayed from before this browser connected. */
    @Message("chat")
    public record ChatLine(@Nullable String from, String text, boolean earlier) {
    }

    /** hiddenBySwitch counts the matching cards the deck can't use. It is sent only when nothing else matched. */
    @Message("catalogue")
    /** printed: the filters chose the printing each row shows, so the browser shows it in place of its own preferred printing. */
    public record CataloguePage(int request, List<CatalogueRow> rows, int total, int offset, int hiddenBySwitch, boolean ranked, boolean printed) {
    }

    /** The deck open in the editor, or none when the editor is closed. */
    @Message("editor")
    public record EditorMessage(@Nullable EditorState state) {
    }

    /**
     * inBrowser says the deck is saved in a guest's browser, not in the host's decks. copyOf names a read-only deck that the first change will copy.
     * commanderZone says the format has a commander. anyPartner says any card may join the commander, as deck legality is off. copyLimit is the most copies allowed of a card other than a basic land, or null for no limit.
     * buildable says Forge can build the deck from its pool (Forja-Mágica).
     * reserve is a quest deck's own sideboard (Forja-Mágica), and is absent for any other deck: such a deck's sideboard field holds the quest's unused cards.
     */
    public record EditorState(String name, String check, GameType format, @Nullable String cardPool, boolean unrestricted,
            boolean inBrowser, @Nullable String copyOf, List<EditorCard> commanders, boolean commanderZone, boolean commanderWanted, boolean anyPartner,
            @Nullable Integer copyLimit, String identity,
            List<EditorGroup> main, List<EditorCard> sideboard, List<EditorLand> lands, DeckStats stats,
            @Nullable String verdict, boolean canUndo, @Nullable String landed,
            boolean limited, boolean buildable, @Nullable String landSet, List<Edition> landSets,
            List<EditorSection> sections, @Nullable List<EditorCard> reserve) {
    }

    /** A section a deck may have beyond the main deck, sideboard and commander, such as planes or schemes. */
    public record EditorSection(DeckSection section, String name, List<EditorCard> cards) {
    }

    public record EditorGroup(String heading, List<EditorCard> cards) {
    }

    /** One card name in a section, however many printings it is split over. mv and colors let the browser group it in other ways. */
    public record EditorCard(String name, int count, String image, String cost, int mv, String colors, int printings,
            List<EditorPrinting> split, @Nullable String problem, boolean foil) {
    }

    /** How many copies of a card in one section are of one printing, named by its image key. */
    public record EditorPrinting(String key, int count) {
    }

    /** A basic land in the row under the main deck. allowed is false when the deck's commanders forbid it. image is the printing a new copy uses. */
    public record EditorLand(String name, int count, boolean allowed, String image) {
    }

    /** What reading a pasted, fetched or dropped list found: a mark for each line, the problems with their fixes, and the resulting deck. betterFormat is the commander format of a list that was read as Constructed. */
    @Message("importResult")
    public record ImportResult(int request, List<ImportLine> lines, List<ImportProblem> problems, ImportSummary summary,
            @Nullable String name, @Nullable Fetched fetched, @Nullable GameType betterFormat) {
    }

    /** A heading is a section heading or the deck's name. */
    public enum ImportLineKind { read, problem, ignored, heading }

    public record ImportLine(ImportLineKind kind) {
    }

    /** line counts from 0. It is -1 for a problem that belongs to no single line, such as a missing commander. */
    public record ImportProblem(int line, String title, String detail, List<ImportFix> fixes) {
    }

    public enum ImportFixKind { use, leaveOut, commander, other }

    /** text is the name to use, or the commander's. */
    public record ImportFix(ImportFixKind kind, @Nullable String text) {
    }

    public record ImportSummary(int cards, int sideboard, int notImported, @Nullable String commander, boolean commanderChosen,
            String colors, @Nullable String verdict, List<EditorGroup> main, List<EditorCard> sideboardCards) {
    }

    /** A list fetched from a site: which site, the link, the text the list was read from, and the format the site gave it. */
    public record Fetched(String site, String url, String text, GameType format) {
    }

    /** An import's name is already used by a deck. The browser asks whether to replace that deck or keep both. */
    @Message("nameTaken")
    public record NameTaken(String name) {
    }

    /**
     * ownLimit is the most copies the card's own rules allow in any deck, in place of the format's limit, or null when its rules set none.
     * It is Integer.MAX_VALUE for a card a deck may hold any number of.
     */
    public record CatalogueRow(String name, String image, String cost, int mv, String colors, String type, @Nullable String pt,
            String heading, int inDeck, @Nullable String problem, @Nullable Integer ownLimit) {
    }

    @Message("cardSearch")
    public record CardSearch(List<String> names) {
    }

    @Message("printings")
    public record Printings(String name, List<Printing> printings) {
    }

    /** One printing of a card: its set's code and name, its year, the part of the set it is in (cards, borderless, showcase and so on), and why it can't be used, if it can't. */
    public record Printing(String name, String edition, String key, String setName, int year, @Nullable String style, @Nullable String problem) {
    }

    /** A guest's deck changed. text is the deck as .dck text to store in its browser, or null when the deck was deleted. */
    @Message("deviceDeck")
    public record DeviceDeck(String id, @Nullable String text, GameType format) {
    }

    /** The deck open in the editor as .dck text, for the browser to save as a file. */
    @Message("deckFileText")
    public record DeckFileText(String name, String text) {
    }

    /** A few buttons, or a list. */
    public enum HostChoiceKind { confirm, choices }

    /** A question outside a match, answered with the indices chosen. */
    @Message("hostChoice")
    public record HostChoice(int id, HostChoiceKind kind, @Nullable String title, @Nullable String message, int min, int max, List<String> options,
            @Nullable List<String> images, @Nullable String pictured) {
    }

    /** A property set to null in a delta has returned to its default. events are in the order the game fired them. */
    @Message("state")
    public record StateMessage(boolean full, long seq, int root,
            @Ts("Record<string, TrackedProps>") Map<String, JsonObject> newObjects,
            @Ts("Record<string, TrackedDelta>") Map<String, JsonObject> deltas,
            List<Integer> visible, List<Integer> localPlayers, @Ts("GameEvent[]") List<Record> events) {
    }

    // Game events describe what happened, never how to show it

    /** A zone that belongs to one player, or to nobody (the stack). */
    public record Place(ZoneType zone, @Nullable PlayerView player) {
    }

    /** A null from means the card was created there. caster is set for a card put on the stack, because the browser does not have that card yet. */
    @Event("cardMoved")
    public record CardMoved(CardView card, @Nullable Place from, @Nullable Place to, @Nullable PlayerView caster) {
    }

    @Event("cardDamaged")
    public record CardDamaged(CardView card, @Nullable CardView source, int amount) {
    }

    @Event("playerDamaged")
    public record PlayerDamaged(PlayerView player, @Nullable CardView source, int amount, boolean combat) {
    }

    public record Attack(CardView attacker, @Nullable GameEntityView defender) {
    }

    @Event("attackersDeclared")
    public record AttackersDeclared(PlayerView player, List<Attack> attacks) {
    }

    public record Block(CardView blocker, CardView attacker) {
    }

    /** The blocks one defending player made. It is empty when that player blocked no attacker. */
    @Event("blockersDeclared")
    public record BlockersDeclared(PlayerView player, List<Block> blocks) {
    }

    /** A spell or an ability went onto the stack. */
    @Event("stackAdded")
    public record StackAdded(@Nullable PlayerView player) {
    }

    /** The card a spell or an ability came from, and whether it did nothing because its targets were gone. */
    @Event("stackResolved")
    public record StackResolved(@Nullable PlayerView player, @Nullable CardView source, boolean fizzled) {
    }

    /** Life gained or lost in any way, damage included. */
    @Event("lifeChanged")
    public record LifeChanged(PlayerView player, int from, int to) {
    }

    @Event("playerCounters")
    public record PlayerCounters(PlayerView player) {
    }

    @Event("cardCounters")
    public record CardCounters(CardView card) {
    }

    /** A null to means the card was removed from what it was attached to. */
    @Event("cardAttached")
    public record CardAttached(CardView card, @Nullable GameEntityView to) {
    }

    @Event("shuffled")
    public record Shuffled(PlayerView player) {
    }

    /** A game began. The first player is decided before anyone looks at a hand, so it is sent here. */
    @Event("gameStarted")
    public record GameStarted(PlayerView first) {
    }

    /** The coin toss before a match's first game. winner is the player who won it. */
    @Event("coinTossed")
    public record CoinTossed(PlayerView winner) {
    }

    /** A player took a mulligan before the game's first turn. */
    @Event("mulliganed")
    public record Mulliganed(PlayerView player) {
    }

    static final List<Class<? extends Record>> EVENTS = MessageJson.marked(Event.class);

    /** Why this player chooses who goes first: the player won the coin toss, or lost the last game. */
    public enum StarterChoice { toss, lastGame }

    /** The opening hand's two questions: keep it or take a mulligan, and which cards a London mulligan puts on the bottom. */
    public enum Opening { keep, bottom }

    /** endsTurn is true when the cancel button ends the turn, as the end turn shortcut does, and not when it undoes or declines. */
    @Message("prompt")
    public record Prompt(String message, boolean priority, @Nullable CardView card, PromptButton ok, PromptButton cancel,
            boolean focusOk, boolean paying, boolean endsTurn, List<CardView> selectable, int selectableMin, List<PlayerView> selectablePlayers,
            List<Integer> selectableStack, List<Integer> highlighted, @Nullable StarterChoice starterChoice, @Nullable Opening opening) {
    }

    /** The engine's buttons the page treats specially. Each is known by its label, which is the only thing the engine sends. */
    public enum ButtonKind { ok, auto, endTurn, alphaStrike, callBack }

    public record PromptButton(String label, boolean enabled, @Nullable ButtonKind kind) {
    }

    @Message("playable")
    public record Playable(List<CardView> cards, List<CardView> autoTap) {
    }

    @Message("zones")
    public record Zones(List<ShownZone> show) {
    }

    public record ShownZone(PlayerView player, ZoneType zone) {
    }

    /** The values of dev mode's two switches for the host's seat. */
    @Message("devState")
    public record DevState(boolean unlimitedLands, boolean viewAll) {
    }

    /** The game written out as a game state, for the browser to save as a file. */
    @Message("devDump")
    public record DevDump(String text) {
    }

    @Message("controls")
    public record Controls(List<PhaseType> myStops, List<PhaseType> otherStops, boolean autoPass, @Nullable String dayTime,
            @Nullable TurnMarker marker, boolean untilEndOfTurn, boolean untilStackEmpty, boolean canRepeat, ServerSettings settings) {
    }

    /** Pass priority until this phase of this side's turn. */
    public record TurnMarker(PhaseType phase, boolean mine) {
    }

    /** The Forge preferences the options dialog shares with the desktop client. */
    public record ServerSettings(boolean interruptAttackers, boolean interruptOpponentSpell, boolean interruptTargeting,
            boolean interruptTriggers, boolean interruptMassRemoval, boolean interruptReveal,
            DeclineScope suggestStackYield, DeclineScope suggestNoActions, boolean suppressAfterYield, boolean suppressOwnTurn, boolean autoPassStops, boolean autoPassAtStart, boolean autoPassDisguise,
            String autoYieldMode, GameLogVerbosity logDetail, boolean devMode,
            String highlightColor, int soundVolume, int musicVolume, String soundSet, List<String> soundSets,
            boolean filteredHands, MulliganRule mulliganRule, List<MulliganRule> mulliganRules,
            String aiProfile, List<String> aiProfiles, boolean ante, String undoMode, boolean draftRanking, List<ShortcutPref> shortcuts) {
    }

    /** One of Forge's keyboard shortcut preferences: its name, its label, and its keys and default keys as Java key codes separated by spaces. */
    public record ShortcutPref(String pref, String label, String keys, String defaultKeys) {
    }

    @Message("log")
    public record LogMessage(boolean full, List<LogEntry> entries) {
    }

    /** An engine log entry and its thumbnail. The browser gets an entry before the card it names, so the thumbnail is worked out here. */
    public record LogEntry(GameLogEntry entry, @Nullable String imageKey) {
    }

    @Message("detail")
    public record Detail(int key, List<CardFace> faces) {
    }

    /** One face of a card as the preview shows it. colors is the face's colour mask, in the same form as the Colors property. turn is the clockwise turn in degrees that makes a sideways picture readable.
     *  printed is the card's English rules, because Forge may translate text. */
    public record CardFace(@Nullable String name, String cost, String type, @Nullable String pt, String text,
            @Nullable String imageKey, int colors, @Nullable String set, @Nullable CardRarity rarity, @Nullable Integer turn,
            @Nullable String printed, @Nullable String shownName, @Nullable String shownType, @Nullable Map<String, String> shownLines) {
    }

    @Message("playerDetail")
    public record PlayerDetail(int key, @Nullable String name, List<String> lines) {
    }

    /** What a right-click on a stack item offers. A field is present only when that choice applies. */
    @Message("stackMenu")
    public record StackMenu(int key, @Nullable Boolean autoYield, @Nullable TriggerDecision trigger) {
    }

    @Message("sound")
    public record Sound(String name, boolean sync) {
    }

    @Message("flash")
    public record Flash() {
    }

    /** A picture the page was told is missing has been downloaded. key is the key the page asked for, and art says it is sleeve art. */
    @Message("pictureReady")
    public record PictureReady(String key, boolean art) {
    }

    /** The game has ended. score is each player's games won in the match so far, once the engine has counted them. */
    @Message("gameOver")
    public record GameOver(List<MatchScore> score) {
    }

    public record MatchScore(PlayerView player, int won) {
    }

    /**
     * Which fields are set depends on the option: a card on the table, a card that is not (a split pile), or a player.
     * A card name to name has only its imageKey, for its preview. An ability gives the card it comes from as its source. A colour gives its mana symbol's letter.
     * sideways says a card that is not on the table is a plane or phenomenon, which is printed sideways.
     */
    public record RequestOption(String label, @Nullable CardView card, @Nullable String name, @Nullable String imageKey,
            @Nullable PlayerView player, @Nullable CardView source, @Nullable String symbol, boolean sideways) {
    }

    /** costs asks for a spell's optional costs, which have no way to decline. */
    public enum ChoiceKind { choices, reveal, costs }

    /**
     * A reveal only shows the list. stackKeys is set when every option is a spell on the stack, so the player picks it on the stack.
     */
    @Request
    public record ChoicesRequest(ChoiceKind kind, @Nullable String message, int min, int max, List<RequestOption> options,
            List<Integer> selected, @Nullable List<Integer> stackKeys, @Nullable Integer atX, @Nullable Integer atY,
            @SerializedName("default") List<Integer> defaultAnswer) {
    }

    public record OrderAnswer(List<Integer> indices, boolean remember) {
    }

    /** bottom is the label of the other end, for an order with a top and a bottom such as a library. faceDown lists the options that are face-down cards shown by their face. */
    @Request("order")
    public record OrderRequest(@Nullable String title, @Nullable String top, @Nullable String bottom, int min, int max, List<RequestOption> options,
            List<Integer> faceDown, List<Integer> selected, boolean remember, @Nullable CardView card, @SerializedName("default") OrderAnswer defaultAnswer) {
    }

    /** Scry and surveil: the whole library, with only the top cards movable. secondPile is where the other pile goes, the library meaning its bottom. */
    @Request("manipulate")
    public record ManipulateRequest(@Nullable String title, List<RequestOption> options, List<Integer> movable, ZoneType secondPile,
            @SerializedName("default") List<Integer> defaultAnswer) {
    }

    /** A row of buttons. The answer is the index of the button pressed. */
    @Request("option")
    public record OptionRequest(@Nullable String title, @Nullable String message, @Nullable CardView card, List<String> labels,
            @SerializedName("default") int defaultAnswer) {
    }

    @Request("text")
    public record TextRequest(@Nullable String title, @Nullable String message, @Nullable String initial, boolean numeric,
            @SerializedName("default") @Nullable String defaultAnswer) {
    }

    /** A whole number from min up, and up to max when there is one. When maySkip allows it, null picks no number. */
    @Request("number")
    public record NumberRequest(@Nullable String message, int min, @Nullable Integer max, boolean maySkip,
            @SerializedName("default") @Nullable Integer defaultAnswer) {
    }

    /** Divide an amount among the options. When maySkip allows it, null skips. For combat damage, lethal is the damage that destroys each option. */
    @Request("distribute")
    public record DistributeRequest(@Nullable String message, int amount, int perMin, List<RequestOption> options, @Nullable CardView card,
            boolean maySkip, @SerializedName("default") List<Integer> defaultAnswer, @Nullable List<Integer> lethal) {
    }

    public record SideboardEntry(String name, String imageKey, int total) {
    }

    /** Between games: how many copies of each card go in the main deck. */
    @Request("sideboard")
    public record SideboardRequest(@Nullable String message, List<SideboardEntry> entries, List<Integer> main,
            @SerializedName("default") List<Integer> defaultAnswer) {
    }

    /** What the sealed setup form can offer, as desktop's sealed dialogs list it. */
    @Message("limitedOptions")
    public record LimitedOptions(List<SealedBlock> blocks, List<SealedBlock> fantasyBlocks, List<Edition> prereleases,
            List<String> templates, List<DraftBlockOption> draftBlocks, List<DraftBlockOption> draftFantasyBlocks, List<String> cubes,
            List<String> themes, @Nullable String lastCube) {
    }

    /** A draftable block. It has no combos when the set of each pack is chosen. podSize is the pod size a draft of it starts with, and picks the pick rule, a DoublePick name. */
    public record DraftBlockOption(String name, int packs, List<String> sets, List<String> codes, List<String> combos, int podSize, DoublePick picks) {
    }

    /** A block's sealed product: how many packs, and the set combinations desktop offers for them. */
    public record SealedBlock(String name, int packs, List<String> codes, List<String> combos) {
    }

    /** A set's code and name. */
    public record Edition(String code, String name) {
    }

    /** The saved offline pools. */
    @Message("limitedPools")
    public record LimitedPools(List<PoolRow> sealed, List<PoolRow> draft) {
    }

    /** One saved pool. changed is the day it was last saved or played, as yyyy-MM-dd. */
    public record PoolRow(String name, boolean built, int deckSize, String colors, @Nullable String changed, List<Opponent> opponents) {
    }

    public record Opponent(String name, String colors) {
    }

    /** pick counts from 1 within the pack. direction is 1 while packs pass to the next seat and -1 while they pass to the previous one. */
    @Message("draft")
    public record DraftState(int step, String product, int pack, int packs, int pick, int packSize, int direction, List<DraftSeat> seats,
            List<DraftCard> cards, List<DraftCard> picks, List<Integer> moved, int clockSeconds, int clockLeftMillis,
            List<DraftLogLine> log, boolean done) {
    }

    /** A line of the draft log: the start of a pack, the player's own pick, or another seat's pick. */
    public enum DraftLogKind { pack, own, seat }

    public record DraftLogLine(DraftLogKind kind, String text) {
    }

    /** A seat in pass order, where seat 0 is the player: how many packs it holds, and whether its player has left. */
    public record DraftSeat(String name, boolean ai, int packs, boolean held) {
    }

    /** rank is desktop's draft score, up to 99, where higher is better. text is the rules text drawn when there is no picture. */
    public record DraftCard(String name, String image, String cost, int mv, String colors, String type, String text, @Nullable String pt,
            CardRarity rarity, @Nullable Integer rank, int pack, int pick, boolean sideboard) {
    }

    /** The Gauntlet page: saved gauntlets, Forge's contests, the decks the player can bring, and the kinds of opponent deck a new gauntlet draws from. */
    @Message("gauntlets")
    public record Gauntlets(boolean commander, List<GauntletRow> saved, List<GauntletRow> contests, List<DeckSummary> decks,
            List<GauntletKind> kinds) {
    }

    /** One gauntlet. completed counts the opponents beaten. deck is the player's deck, or null for a contest that asks for one. */
    public record GauntletRow(String name, String title, int opponents, int completed, @Nullable String deck, @Nullable String changed,
            List<GauntletRound> rounds) {
    }

    /** An opponent in order, and the score against it so far, or an empty record before it is played. */
    public record GauntletRound(String name, String record) {
    }

    /** A kind of opponent deck: a DeckType constant and its name in Forge's language. */
    public record GauntletKind(String id, String name) {
    }

    /**
     * The Quest page: the saved quests, the current one's standing, and what a new quest can start from. current is null when no
     * quest is loaded. made is set once, on the answer to a new quest, so the page leaves its form.
     */
    @Message("quests")
    public record Quests(List<QuestRow> saved, @Nullable QuestStanding current, @Nullable QuestResult result, List<String> formats, List<String> precons, List<QuestWorldChoice> worlds,
            boolean made, @Nullable QuestUnlocked unlocked) {
    }

    /** The set the change before this page unlocked, and the bonus cards the quest got with it. */
    public record QuestUnlocked(String name, List<String> cards) {
    }

    /** A world a quest can start in. ownCards means the world decides the starting cards, so the page's choice of them is not used. */
    public record QuestWorldChoice(String name, boolean ownCards) {
    }

    /** A saved quest. difficulty is 0 to 3. */
    public record QuestRow(String name, boolean fantasy, boolean commander, int difficulty, int wins, int losses, long credits, @Nullable String world) {
    }

    /** The current quest's standing, as desktop's quest screens show it. travelLoses says travelling to another world now loses the challenges on offer. */
    public record QuestStanding(String name, boolean fantasy, boolean commander, int difficulty, int level, int wins, int losses, int streak,
            int bestStreak, long credits, int life, int cards, List<QuestDeckRow> decks, @Nullable String deck, List<QuestDuelRow> duels,
            List<QuestChallengeRow> challenges, int challengeIn, int matchLength, @Nullable QuestPrep prep, @Nullable String world,
            @Nullable String format, boolean travelLoses, @Nullable QuestUnlocks unlocks) {
    }

    /**
     * The sets a quest can add to its format, or null for a quest that cannot: one without a format that unlocks sets, or one in
     * a world with cards of its own. tokens counts the unlocks it may spend now, and offers are the sets one of them can pay for.
     * Without a token, nextIn is how many wins earn the next one.
     */
    public record QuestUnlocks(int tokens, int nextIn, List<QuestUnlockOffer> offers) {
    }

    /** A set on offer. code is what an unlock names it by, and price is in credits. */
    public record QuestUnlockOffer(String code, String name, int price) {
    }

    /**
     * What a Fantasy quest takes into its matches, as desktop's Duels and Challenges screens offer it. plant says whether the
     * plant is summoned, and is null while the quest owns none. pets are the pets the quest owns, and pet the one summoned.
     * matchLengths are the match lengths its charms allow. zeppelin is 0 without one, 1 when it can fly to other challenges, and
     * 2 once it has flown, until the next match is over.
     */
    public record QuestPrep(@Nullable Boolean plant, List<String> pets, @Nullable String pet, List<Integer> matchLengths, int zeppelin) {
    }

    /** Where the current quest's draft tournaments stand: none on offer, some to pick from, a drafted deck to prepare, or a tournament being played. */
    public enum QuestDraftMode { none, select, deck, active }

    /**
     * The current quest's draft tournaments, as desktop's Tournaments screen shows them. finishes counts the tournaments ended in
     * first to fourth place. events are the tournaments on offer, entered by their place in this list. formats are what a token
     * can make a tournament of, sent while the quest has a token. current is the tournament entered, once its draft is done.
     * prizes is what the tournament just left paid, in the answer to leaving it.
     */
    @Message("questDrafts")
    public record QuestDrafts(QuestDraftMode mode, long credits, int tokens, List<Integer> finishes, List<QuestDraftRow> events,
            List<String> formats, @Nullable QuestTournament current, @Nullable QuestDraftPrizes prizes) {
    }

    /** A tournament on offer. boosters names the set of each pack, fee is in credits, and it stays on offer for wins more wins. */
    public record QuestDraftRow(String title, List<String> boosters, int fee, int wins) {
    }

    /**
     * The tournament the quest is in. bracket has its fifteen places as desktop keeps them: eight players, the four winners of
     * the first round, the two of the second, and the champion. deckCards counts the main deck, and deckProblem says why it
     * cannot be played. opponent names who the player meets next, when both are known. place is the player's finish so far, 1 to 4.
     */
    public record QuestTournament(String title, boolean started, List<QuestBracketSlot> bracket, boolean matchesLeft, int place, int deckCards,
            @Nullable String deckProblem, @Nullable String opponent) {
    }

    /** A place of the bracket. name is null until its match has been played. */
    public record QuestBracketSlot(@Nullable String name, boolean you, int avatar) {
    }

    /** What a tournament paid when it was left. place is 1 to 4, and 0 for a tournament left before it started. */
    public record QuestDraftPrizes(String title, int place, List<QuestReward> rewards) {
    }

    /** A Fantasy quest's bazaar: its stalls and what each sells now. bought names the item the last purchase bought. */
    @Message("questBazaar")
    public record QuestBazaar(long credits, int life, List<QuestStall> stalls, @Nullable String bought) {
    }

    /** A stall of the bazaar. name is what a purchase names it by, title what it is called, and about its keeper's words. */
    public record QuestStall(String name, String title, String about, List<QuestBazaarItem> items) {
    }

    /** Something a stall sells: an item, or the next level of a pet. gain is what the stall pays the quest for taking it, which only the pound of flesh has. */
    public record QuestBazaarItem(String name, String description, int price, int gain) {
    }

    /**
     * A challenge the current quest offers: a duel under its own rules, for a bounty. difficulty is EASY, MEDIUM, HARD or EXPERT.
     * reward is the bounty in credits, and cards how many cards come with it. life is the player's starting life when the
     * challenge sets it, and opponentLife the opponent's. ownDeck is false when the challenge hands the player its deck. A
     * challenge that is not repeatable is gone once it is played, won or lost, unless it is persistent, which stays until it is won.
     */
    public record QuestChallengeRow(String title, String difficulty, @Nullable String description, int reward, int cards, @Nullable Integer life,
            int opponentLife, boolean ownDeck, boolean repeatable, boolean persistent) {
    }

    /** An opponent the current quest offers a duel against. difficulty is EASY, MEDIUM, HARD or EXPERT. random marks the duel against an opponent that is not named beforehand. */
    public record QuestDuelRow(String title, String difficulty, @Nullable String description, boolean random) {
    }

    /**
     * The current quest's card shop: what it sells and what the quest's cards sell for. sellPercent is the share of a card's value
     * the shop pays, and sellLimit the most it pays for one card, or 0 for no limit. After a purchase, bought names the item, and
     * found the cards it put into the quest when it was a pack or a deck. After a sale, sold is how many cards went, which is none
     * when there were no extra copies to sell, and earned what they paid.
     */
    @Message("questShop")
    public record QuestShop(long credits, int sellPercent, int sellLimit, List<QuestShopItem> stock, List<QuestShopItem> mine,
            @Nullable String bought, @Nullable List<String> found, @Nullable Integer sold, long earned) {
    }

    /**
     * A row of the shop. kind is card, booster, tournament, bundle, box, deck or other. A card has its rarity and edition. image
     * is the key of the item's picture. note is what the player should know before buying. count is how many the shop has, or
     * the quest for a card it owns, and decks how many of the quest's decks use that card.
     */
    public record QuestShopItem(String name, String kind, @Nullable String rarity, @Nullable String edition, boolean foil, String image,
            @Nullable String note, int price, int count, int decks) {
    }

    /**
     * The Planar Conquest page (Forja-Mágica): the saved conquests, the current one's standing, and the planes a new conquest can
     * start on. current is null when no conquest is loaded, and commanders is then empty. made is set once, on the answer to a new conquest, so the page leaves
     * its form.
     */
    @Message("conquests")
    public record Conquests(List<ConquestRow> saved, @Nullable ConquestStanding current, List<ConquestCommanderRow> commanders,
            List<ConquestPlaneChoice> planes, boolean made, @Nullable ConquestMap map, @Nullable ConquestResult result, @Nullable ConquestTravel travel) {
    }

    /**
     * The current plane as a grid of events. Each region is rows by cols events, and the regions go from the first, where a conquest
     * starts, upwards. cells holds every event, region by region, row by row. here is the event the planeswalker stands on, which
     * is the one a battle is fought against. notice says how the player's excluded sets change this plane's rewards, if they do.
     */
    public record ConquestMap(String plane, int rows, int cols, List<ConquestRegionRow> regions, List<ConquestCell> cells, ConquestSpot here,
            @Nullable String notice) {
    }

    /** A region of the plane. colors holds the letters of its colours, and art the key of the card whose art stands for it, if any. */
    public record ConquestRegionRow(String name, String colors, @Nullable String art) {
    }

    /**
     * An event's square on the map. tier is the highest tier conquered, or -1. open says the planeswalker can go there: the square is
     * conquered or beside a conquered one. event and art are null for a square that is not open, as the mobile app hides it in fog.
     */
    public record ConquestCell(int region, int row, int col, int tier, boolean open, @Nullable String event, @Nullable String art, int wins, int losses) {
    }

    /** The event the planeswalker stands on. variants names the game variants its battle uses, and opponent is the card that leads its deck, if any. */
    public record ConquestSpot(int region, int row, int col, String event, String regionName, List<String> variants, String opponentName,
            @Nullable ConquestCard opponent, @Nullable String description, boolean conquered, int wins, int losses) {
    }

    /**
     * How the last battle ended and what it gave, for the page to show once. left says the player walked out, which counts as a loss.
     * chaosBattle says it was a chaos battle, and chaos that the Chaos Wheel now calls for one.
     */
    public record ConquestResult(String event, String opponent, boolean won, boolean left, boolean chaosBattle, List<ConquestPrize> prizes, boolean chaos) {
    }

    /** One thing a won battle gave. cards holds the cards it unlocked, each with the shards given instead when it was already owned. */
    public record ConquestPrize(String title, @Nullable String text, List<ConquestPrizeCard> cards) {
    }

    public record ConquestPrizeCard(String name, String image, String rarity, int shards) {
    }

    /**
     * The Aether under the filters named: the shards the conquest has, what a pull costs (0 when no card passes), and how many cards
     * are left of exactly the chosen rarity, of every rarity the filters let through, and on the whole plane. odds words each rarity
     * filter's odds, in the filters' order. pulled is the card a pull bought, and failed says a pull was asked and could not be made.
     */
    /**
     * A page of the current conquest's collection, or of its exile. total counts the cards that match query, and rows start at
     * offset among them. collection and exile count every card of each. exilePercent and retrievePercent say what exiling gives
     * and retrieving costs, against the shards a duplicate card is worth.
     */
    @Message("conquestCollection")
    public record ConquestCollectionPage(boolean exiled, String query, int total, int offset, List<ConquestCollectionCard> rows, int shards,
            int collection, int exile, int exilePercent, int retrievePercent) {
    }

    /** A card of the collection or the exile. shards is what exiling it gives, or what retrieving it costs. */
    public record ConquestCollectionCard(int index, String name, String rarity, String edition, String image, int shards) {
    }

    /**
     * Where the current conquest can go: every plane it can reach, what unlocking the next one costs in planeswalk emblems, and the
     * planeswalker cards it can walk with.
     */
    public record ConquestTravel(List<ConquestWorld> worlds, int cost, int emblems, List<ConquestCard> planeswalkers) {
    }

    /** A plane the conquest can reach. name is what the page sends back, and image the key of one of the plane's cards, if it has any. */
    public record ConquestWorld(String name, String title, String description, int events, boolean unlocked, boolean current, @Nullable String image) {
    }

    @Message("conquestAether")
    public record ConquestAether(String colors, String type, String rarity, String cmc, int shards, int cost, int exact, int matching, int pool,
            List<String> odds, @Nullable ConquestPrizeCard pulled, boolean failed) {
    }

    /**
     * A commander of the current conquest. origin is the plane it comes from, if any. cards counts its deck's main cards, and
     * problem says why the deck cannot be played, or is null. selected marks the commander the battles use.
     */
    public record ConquestCommanderRow(String name, String image, @Nullable String origin, int wins, int losses, int cards,
            @Nullable String problem, boolean selected) {
    }

    /** A saved conquest. progress is the share of all events conquered, such as 12%. */
    public record ConquestRow(String name, String progress, String plane, int shards, int cards) {
    }

    /** A plane a conquest can start on. name is what the page sends back, and image the key of one of the plane's cards, if it has any. */
    public record ConquestPlaneChoice(String name, String title, String description, int events, @Nullable String image) {
    }

    /** A card by name with the key of its picture. */
    public record ConquestCard(String name, String image) {
    }

    /** What a new conquest on a plane can start with. planeswalkers is empty until a commander is named. */
    @Message("conquestChoices")
    public record ConquestChoices(String plane, @Nullable String commander, List<ConquestCard> commanders, List<ConquestCard> planeswalkers) {
    }

    /**
     * The current conquest's standing. conquered and events count the current plane's events, and wins and losses the battles
     * fought on it.
     */
    public record ConquestStanding(String name, String progress, String plane, String region, ConquestCard commander, ConquestCard planeswalker,
            int shards, int emblems, int cards, int commanders, int planes, int planesTotal, int conquered, int events, int wins, int losses) {
    }

    /**
     * A page of every card the current quest may hold, for reading only (Forja-Mágica). total counts the cards that match query,
     * and rows start at offset among them.
     */
    @Message("questCatalog")
    public record QuestCatalogPage(String query, int total, int offset, List<QuestCatalogCard> rows) {
    }

    /** A card in one edition, whatever its art. value is what the shop asks for it, owned how many the quest has, and stock how many the shop sells now. */
    public record QuestCatalogCard(String name, String rarity, String edition, String image, int value, int owned, int stock) {
    }

    /** How the last duel ended and what it paid, for the Quest page to show once. left says the player walked out of the match, which counts as a loss. */
    public record QuestResult(String opponent, boolean won, boolean left, List<QuestReward> rewards) {
    }

    /** One reward or penalty, as desktop's quest result screen words it. cards names the cards it gave or took. */
    public record QuestReward(@Nullable String title, @Nullable String message, List<String> cards) {
    }

    /** A deck of the current quest. cards counts every section but the sideboard, and problem says why the deck cannot be played, or is null. */
    public record QuestDeckRow(String name, int cards, @Nullable String problem) {
    }

    /** The Puzzle page: every puzzle Forge ships, and which ones this player has solved. */
    @Message("puzzles")
    public record Puzzles(List<PuzzleRow> puzzles) {
    }

    /** One puzzle. file names it in commands. goal, difficulty and description are the puzzle's own text, which Forge has only in English. */
    public record PuzzleRow(String file, String name, @Nullable String goal, @Nullable String difficulty, int turns, @Nullable String description,
            @Nullable String opponent, boolean humanControl, boolean solved) {
    }

    /** A gauntlet game's result. nextRound means the match was won and rounds are still left to play, and restart that the round may be played again. */
    @Message("limitedResult")
    public record LimitedResult(int round, int rounds, int wins, int losses, boolean matchOver, boolean nextRound, boolean restart) {
    }

    /**
     * The Rogue Commander page (Forja-Mágica): the player's progress, the commanders a run can start with, the run in progress and
     * the past runs. question is what the mode waits on the player to answer. busy is set while a step runs and nothing is asked.
     */
    @Message("rogue")
    public record Rogues(RogueStanding standing, List<RogueCommanderRow> roster, @Nullable RogueRunRow run, List<RogueHistoryRow> history,
            @Nullable RogueQuestion question, boolean busy, @Nullable RogueMapView map, RogueAetherView aether) {
    }

    /** descension says the mode is open, and levels how many levels it has. */
    public record RogueStanding(int started, int completed, int won, int matchesWon, int matchesLost, int echoes, int sparks,
            boolean descension, int levels, String playtime) {
    }

    /** A commander a run can start with. name is what the page sends back. unlock says how a locked one opens. descension is the highest level open to it. */
    public record RogueCommanderRow(String name, String commander, @Nullable String image, @Nullable String description, @Nullable String theme,
            boolean unlocked, @Nullable String unlock, int cards, int wins, int descension) {
    }

    /** The run in progress. node counts the nodes completed out of nodes. */
    public record RogueRunRow(String commander, @Nullable String image, int life, int maxLife, int gold, int cards, int node, int nodes,
            int descension, String time) {
    }

    public record RogueHistoryRow(String commander, String outcome, @Nullable String detail, @Nullable String when, String time, int descension) {
    }

    /**
     * The Aether: what Echoes and Sparks have built for every run to come. energy of slots Aetherworks are switched on. upgrade
     * is the Aether's next upgrade, absent when there is none left or they are not open yet (upgrades says whether they are).
     */
    public record RogueAetherView(int echoes, int sparks, int energy, int slots, int level, int levels, List<RogueWork> works,
            @Nullable RogueAetherUpgrade upgrade, boolean upgrades) {
    }

    /** An Aetherwork. rank 0 is not built. cost is the Echoes of the next rank, absent at the highest. locked needs an upgrade. */
    public record RogueWork(String id, String name, String text, int rank, int maxRank, @Nullable Integer cost, boolean affordable, boolean active,
            boolean canToggle, boolean locked) {
    }

    public record RogueAetherUpgrade(String name, String text, int sparks, int echoes, boolean affordable) {
    }

    /**
     * The run's path. enter names what the Enter button does at the node the run is on. rerolls is how many times its plane can be
     * rolled again, and rerollText says what the roll does or why it cannot be done.
     */
    public record RogueMapView(List<RogueNode> nodes, int rows, String enter, int rerolls, boolean canReroll, @Nullable String rerollText) {
    }

    /**
     * A node of the path. index is what the page sends back. kind is NORMAL, ELITE or BOSS for a plane, and else SANCTUM, BAZAAR,
     * EVENT or CHEST. here is the node the run is on, and open one it can go to instead. A hidden node shows nothing but its kind.
     */
    public record RogueNode(int index, int row, int col, String kind, boolean done, boolean here, boolean open, boolean hidden,
            @Nullable String name, @Nullable String foe, @Nullable String image, int life, int gold, int wrathful, int cursed) {
    }

    /**
     * What Rogue Commander asks the player. The answer is one of the choices or buttons, with min to max of the cards picked when
     * it has cards. speaker is who says the text, if someone does. gold is what the player may spend on cards that have a price.
     */
    public record RogueQuestion(int id, String title, @Nullable String speaker, String text, List<RogueChoice> choices, List<RogueCard> cards,
            int min, int max, List<String> buttons, @Nullable Integer gold) {
    }

    public record RogueChoice(String label, @Nullable String text, boolean enabled) {
    }

    /**
     * A card of a question. In a shop it has a price, and the cards picked may cost no more than the question's gold: was is the
     * price before a discount, tag what kind of thing is sold when it is not a card for the deck, and text what it does.
     */
    public record RogueCard(String name, String image, @Nullable Integer price, @Nullable Integer was, @Nullable String tag, @Nullable String text) {
    }

    /** Every message record. The TypeScript is generated from these. */
    static final List<Class<? extends Record>> MESSAGES = MessageJson.marked(Message.class);

    static final List<Class<? extends Record>> REQUESTS = MessageJson.marked(Request.class);
}
