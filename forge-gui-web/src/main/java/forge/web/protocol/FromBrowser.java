package forge.web.protocol;

import com.google.gson.JsonElement;
import forge.card.DraftOptions.DoublePick;
import forge.deck.DeckSection;
import forge.game.GameType;
import forge.game.phase.PhaseType;
import forge.gamemodes.match.DrawOfferMessage;
import forge.gamemodes.match.NextGameDecision;
import forge.gamemodes.limited.LimitedPoolType;
import forge.gamemodes.net.EventFormat;
import forge.web.protocol.MessageJson.Command;
import forge.web.protocol.MessageJson.Nullable;
import forge.web.protocol.MessageJson.Ts;

import java.util.List;

/** Every message the browser sends the server. src/main/ts/protocol.gen.ts is generated from these. */
public final class FromBrowser {
    private FromBrowser() {
    }

    /** Messages that are only a name. */
    public enum Plain { decks, join, ownRoom, lobby, leaveLobby, addresses, cardSets, netDecks, leave, limitedLeave, poolClose, draftDiscard, gauntletNext, gauntletRestart, gauntletLeave, puzzleOpen, puzzleLeave, questOpen, questLeave, conquestOpen, conquestLeave, conquestBattle, conquestChaos, conquestResultSeen, rogueOpen, rogueLeave, rogueAbandon, rogueEnter, rogueReroll, accountsList, collectionOpen, questResultSeen, questShop, questShopSellExtras, questBazaar, questDrafts, questDraftCancel, questDraftDeck, questDraftBegin, questDraftNext, eventStart, eventNew,
        ok, cancel, endTurn, stopYield, autoPass, undo, concede, macroRepeat,
        editorClose, editorUndo }

    @Command
    public record Bare(Plain t) {
    }

    /** Opens a table others can join. When limited is not null, the table is set up from the start for a draft or sealed event. */
    @Command("invite")
    public record Invite(@Nullable EventFormat limited) {
    }

    /** Sits down at another player's open table (Forja-Mágica). */
    @Command("joinTable")
    public record JoinTable(String owner) {
    }

    /** Takes the host's seat. A browser on another machine gives the host password when one is set. */
    @Command("claimHost")
    public record ClaimHost(@Nullable String password) {
    }

    /** The name and avatar this browser plays under. Both are chosen before anything else. A guest's browser also sends the sleeve it last chose. */
    @Command("setName")
    public record SetName(String name, @Nullable Integer avatar, @Nullable Integer sleeve) {
    }

    @Command("chat")
    public record Say(String text) {
    }

    /** A script error in the page. Without this message, the server's log would never record it. */
    @Command("pageError")
    public record PageError(String text) {
    }

    /** The host gives a disconnected player's seat to a waiting player. That player continues from where the seat was left. */
    @Command("giveSeat")
    public record GiveSeat(String from, String to) {
    }

    /** The host takes away a disconnected player's seat. At the table the seat becomes open. In a match the AI plays it. */
    @Command("dropPlayer")
    public record DropPlayer(String name) {
    }

    @Command("ready")
    public record Ready(boolean ready) {
    }

    public enum SeatAction { openSeat, aiSeat, removeSeat }

    @Command
    public record SeatCommand(SeatAction t, int index) {
    }

    /** How many seats the table has. Seats are added and removed at the end. A seat a person holds is never removed. */
    @Command("setPlayerCount")
    public record SetPlayerCount(int count) {
    }

    /** Changes one or more of a seat's choices. A field left out is not changed. A blank name gives an AI seat a new random name.
     *  aiProfile is how an AI seat plays, one of the table's aiProfiles. */
    @Command("setSeat")
    public record SetSeat(int index, @Nullable String name, @Nullable String deck, @Nullable Integer avatar,
            @Nullable Integer sleeve, @Nullable Integer commander, @Nullable String aiProfile) {
    }

    /** How many games the table's match is: 1, 3 or 5. */
    @Command("setMatchLength")
    public record SetMatchLength(int games) {
    }

    /** The highest Commander bracket the table plays at, 1 to 4, or 5 for any. */
    @Command("setMaxBracket")
    public record SetMaxBracket(int bracket) {
    }

    @Command("setFormat")
    public record SetFormat(GameType format) {
    }

    /** Switches a casual variant on or off. The engine decides what else that switches off. */
    @Command("setVariant")
    public record SetVariant(GameType variant, boolean on) {
    }

    @Command("setArchenemy")
    public record SetArchenemy(int index) {
    }

    /** How many teams the seats are dealt into, or 0 for a free-for-all. */
    @Command("setTeams")
    public record SetTeams(int count) {
    }

    @Command("setTeam")
    public record SetTeam(int index, int team) {
    }

    /** A seat's planar deck, scheme deck or avatar: the section's name and a choice key from its list. */
    @Command("setSeatExtra")
    public record SetSeatExtra(int index, String section, String choice) {
    }

    @Command("extraChoices")
    public record AskExtraChoices(int index, String section) {
    }

    /** A card pool for Constructed, or null to remove the restriction. */
    @Command("setCardPool")
    public record SetCardPool(@Nullable String cardPool) {
    }

    @Command("deckDetails")
    public record AskDeckDetails(String key) {
    }

    public enum DeckQueryKind { card, sideboard, set }

    /** Which listed decks hold a card in the main deck or the sideboard, or cards from a set. */
    @Command("deckQuery")
    public record DeckQuery(DeckQueryKind kind, String value) {
    }

    @Command("hostChoice")
    public record HostChoiceAnswer(int id, List<Integer> value) {
    }

    @Command("cardSearch")
    public record SearchCards(String query) {
    }

    /** A card's printings. cardPool, when set, marks the printings outside it. */
    @Command("printings")
    public record AskPrintings(String name, @Nullable String cardPool) {
    }

    @Command("sleeveArt")
    public record SleeveArt(int index, String key, int offset) {
    }

    /** Removes a card-art sleeve from the saved ones. A deck that already uses it keeps it. */
    @Command("forgetSleeveArt")
    public record ForgetSleeveArt(String key) {
    }

    @Command("start")
    public record Start(boolean spectate) {
    }

    /** The format the start page's deck finder lists, while no table is open. */
    @Command("browseFormat")
    public record BrowseFormat(GameType format) {
    }

    /** Opens a deck from the finder or the planar deck menu by key, or a new deck for a format. seat is the seat whose finder it came from. copy edits a copy. */
    @Command("editorOpen")
    public record EditorOpen(@Nullable String key, @Nullable GameType newFormat, @Nullable Integer seat, boolean copy) {
    }

    /** reserve and unreserve move a quest's card into and out of the deck's own sideboard, and autoBuild builds a limited deck from its pool (Forja-Mágica). */
    public enum EditOp { add, remove, move, commander, partner, printings, lands, landSet, suggestLands, autoBuild, foil, randomPlanes, reserve, unreserve }

    /** A name and a count. The name is a card printing's image key in a printings change, or a basic land's name in a lands change. */
    public record CountedName(String name, int count) {
    }

    @Command("editorEdit")
    public record EditorEdit(EditOp op, @Nullable String name, @Nullable DeckSection from, @Nullable DeckSection to, int count,
            @Nullable List<CountedName> printings, @Nullable List<CountedName> lands) {
    }

    @Command("editorRename")
    public record EditorRename(String name) {
    }

    /** "Check legality against": a format, a card pool for Constructed, or no restriction at all. */
    @Command("editorCheck")
    public record EditorCheck(GameType format, @Nullable String cardPool, boolean unrestricted) {
    }

    public enum DeckOp { duplicate, delete, file }

    @Command("editorDeck")
    public record EditorDeck(DeckOp op) {
    }

    /** Deletes one of the player's own decks from the finder, without opening it. */
    @Command("deckDelete")
    public record DeckDelete(String key) {
    }

    /** Stars one of the decks the finder lists, or removes its star. */
    @Command("deckFavourite")
    public record DeckFavourite(String key, boolean on) {
    }

    /** A page of the catalogue. request is sent back with the answer, so a late answer to an old query is dropped. */
    @Command("catalogue")
    public record CatalogueQuery(int request, String text, String colours, String type, String filters, String sort, int offset,
            boolean showAll,
            @Nullable List<String> sets, @Nullable String format, @Nullable DeckSection section) {
    }

    @Command("importRead")
    public record ImportRead(int request, String text, GameType format, @Nullable String cardPool, boolean unrestricted) {
    }

    @Command("importFetch")
    public record ImportFetch(int request, String url) {
    }

    /** use puts the deck on a seat, edit opens it, and save keeps it. add and replace change the deck open in the editor. */
    public enum ImportAction { use, edit, save, add, replace }

    /** What to do when the name is taken: replace that deck, or keep both. */
    public enum Clash { replace, keep }

    @Command("importCommit")
    public record ImportCommit(String text, String name, GameType format, @Nullable String cardPool, boolean unrestricted,
            ImportAction action, @Nullable Integer seat, @Nullable String url, @Nullable Clash clash) {
    }

    /** A .dck file's text, saved as a deck of the format without using the importer. */
    @Command("deckFile")
    public record DeckFile(String text, GameType format, @Nullable Clash clash) {
    }

    /** A deck a guest keeps in its browser: the id it is stored under, the deck as .dck text, and its format. */
    public record DeviceDeckText(String id, String text, @Nullable GameType format) {
    }

    /** Every deck a guest keeps in its browser. It is sent once each time the guest connects. */
    @Command("deviceDecks")
    public record DeviceDecks(List<DeviceDeckText> decks) {
    }

    @Command("reply")
    public record Reply(int id, @Ts("unknown") JsonElement value) {
    }

    /** A click on a card. menu means the right button. x and y place the list of abilities the click may open. */
    @Command("selectCard")
    public record SelectCard(int key, boolean menu, int x, int y) {
    }

    public enum KeyAction { selectPlayer, selectStackItem, detail, playerDetail, stackMenu }

    /** An action on one object in the game, named by its delta key. */
    @Command
    public record KeyCommand(KeyAction t, int key) {
    }

    public enum YieldAction { autoYield, alwaysYes, alwaysNo, yieldToStack, yieldToEntireStack }

    @Command("stackYield")
    public record StackYield(int key, YieldAction action) {
    }

    /** The Always Yes and Always No shortcuts, for the ability on top of the stack. */
    @Command("autoYieldTop")
    public record AutoYieldTop(boolean yes) {
    }

    /** Sets every stop of one row instead of toggling them, so a browser can restore its remembered stops. Null phases means Forge's defaults. */
    @Command("setStops")
    public record SetStops(boolean mine, @Nullable List<PhaseType> phases) {
    }

    public enum PhaseAction { toggleStop, toggleMarker }

    /** A stop, or a pass-priority-until marker, at a phase of the player's own turns (mine) or the opponents' turns. */
    @Command
    public record PhaseCommand(PhaseAction t, PhaseType phase, boolean mine) {
    }

    /** Pays with one colour from the mana pool. color is its bit, as in the player's Mana property. */
    @Command("useMana")
    public record UseMana(byte color) {
    }

    /** How the host's generators build decks. singletons means one copy of each card. */
    @Command("setDeckGen")
    public record SetDeckGen(boolean singletons, boolean noArtifacts) {
    }

    @Command("setSetting")
    public record SetSetting(String key, String value) {
    }

    /** Forge's developer cheats, by their names in IDevModeCheats. state only asks for the current values of the two switches. */
    public enum DevAction { state, unlimitedLands, viewAll, generateMana, tutorForCard, addCardToHand, addCardToBattlefield,
        addTokenToBattlefield, addCardToLibrary, addCardToGraveyard, addCardToExile, repeatLastAddition, castASpell,
        exileCardsFromHand, exileCardsFromBattlefield, removeCardsFromGame, addCountersToPermanent,
        removeCountersFromPermanent, tapPermanents, untapPermanents, setPlayerLife, winGame,
        riggedPlanarRoll, planeswalkTo, setupGameState, dumpGameState }

    /** A cheat for the host's own seat. text is the game state to set up, for setupGameState. */
    @Command("dev")
    public record Dev(DevAction action, @Nullable String text) {
    }

    @Command("nextGame")
    public record NextGame(NextGameDecision decision) {
    }

    /** Offers a draw, or answers another player's offer. */
    @Command("drawOffer")
    public record DrawOfferCommand(DrawOfferMessage.Action action) {
    }

    public enum AutoDecisionAction { list, remove, clear, clearOrders, disableYields, disableTriggers }

    /** Lists or forgets the player's auto-yields and trigger answers, or forgets saved ability orders. disableYields and disableTriggers switch either kind off when on is true. */
    @Command("autoDecisions")
    public record AutoDecisionCommand(AutoDecisionAction action, @Nullable String key, boolean on) {
    }

    /** Opens the Limited pages for a kind of event. With resume, it opens the pool saved last directly. */
    @Command("limitedOpen")
    public record LimitedOpen(EventFormat kind, boolean resume) {
    }

    /** Opens a sealed pool. The fields that product does not need are null. */
    @Command("sealedCreate")
    public record SealedCreate(LimitedPoolType product, @Nullable String block, @Nullable String combo, @Nullable String edition,
            @Nullable String template, @Nullable String cubeId, int packs, String name, boolean replace) {
    }

    /** Starts an offline booster draft. The fields that product needs are set. combo is "A/B/C". pickRule is null for the set's own. */
    @Command("draftStart")
    public record DraftStart(LimitedPoolType product, @Nullable String block, @Nullable String combo, @Nullable String cube, @Nullable String theme,
            @Nullable String cubeId, @Nullable DoublePick pickRule) {
    }

    /** Picks the card at index from the pack. step is the draft state the click was made on, and a pick with an old step is ignored. */
    @Command("draftPick")
    public record DraftPick(int step, int index, boolean sideboard) {
    }

    /** Moves the pick at index, in the order picked, into the sideboard or back into the main deck. */
    @Command("draftMove")
    public record DraftMove(int index, boolean sideboard) {
    }

    /** Saves a finished draft. replace means the player agreed to replace a draft with the same name. */
    @Command("draftSave")
    public record DraftSave(String name, boolean replace) {
    }

    /** Opens a saved pool's opponents screen. */
    @Command("poolOpen")
    public record PoolOpen(String name) {
    }

    /** Opens a saved pool's deck in the editor. */
    @Command("poolEdit")
    public record PoolEdit(String name) {
    }

    @Command("poolDelete")
    public record PoolDelete(String name) {
    }

    /** Against one opponent, against count opponents at once, or against each in turn. */
    public enum PoolPlayMode { one, several, gauntlet }

    /** Plays a pool's deck against one of its opponents. opponent is 0-based. games is the number of games in the match. */
    @Command("poolPlay")
    public record PoolPlay(String name, @Nullable PoolPlayMode mode, int opponent, int count, int games) {
    }

    /** Opens the Gauntlet page: the saved gauntlets, the contests and the form for a new one. commander picks Commander gauntlets. */
    @Command("gauntletOpen")
    public record GauntletOpen(boolean commander) {
    }

    /** Starts a new quick gauntlet with the deck behind the key, against opponents decks of the kinds named (DeckType constants). */
    @Command("gauntletQuick")
    public record GauntletQuick(String deck, int opponents, List<String> kinds) {
    }

    /** Continues a saved gauntlet, from the round after its last finished one. */
    @Command("gauntletResume")
    public record GauntletResume(String name) {
    }

    @Command("gauntletDelete")
    public record GauntletDelete(String name) {
    }

    /** Starts one of Forge's contests. deck is used only when the contest has no deck of the player's own. */
    @Command("gauntletContest")
    public record GauntletContest(String name, @Nullable String deck) {
    }

    /**
     * Starts a new quest (forge.web.quest). difficulty is 0 to 3. pool is complete, format or precon, and format or precon names the
     * sanctioned format or the preconstructed deck. world is a quest world's name, or null for the main world.
     */
    @Command("questNew")
    public record QuestNew(String name, int difficulty, boolean fantasy, boolean commander, String pool, @Nullable String format,
            @Nullable String precon, @Nullable String world, boolean duplicates) {
    }

    /** Makes a saved quest the current one. */
    @Command("questLoad")
    public record QuestLoad(String name) {
    }

    @Command("questDelete")
    public record QuestDelete(String name) {
    }

    /** What to do with a deck of the current quest. create makes an empty deck and opens it in the editor, and use makes it the deck the quest's duels are played with. */
    public enum QuestDeckOp { create, open, delete, use }

    @Command("questDeck")
    public record QuestDeck(QuestDeckOp op, String name) {
    }

    /** Gives a deck of the current quest another name. */
    @Command("questDeckRename")
    public record QuestDeckRename(String name, String to) {
    }

    /**
     * Asks what a new conquest on this plane can start with (forge.web.conquest): the plane's commanders, and with a commander
     * named, the planeswalkers that go with it.
     */
    @Command("conquestChoices")
    public record ConquestChoicesAsk(String plane, @Nullable String commander) {
    }

    public enum ConquestCommanderOp { select, edit }

    /** Puts a commander of the current conquest in use for the battles, or opens its deck in the deck editor. name is the commander's card name. */
    @Command("conquestCommander")
    public record ConquestCommanderAsk(ConquestCommanderOp op, String name) {
    }

    /** Starts a new conquest. plane, commander and planeswalker are names among the choices the page was sent. */
    @Command("conquestNew")
    public record ConquestNew(String name, String plane, String commander, String planeswalker) {
    }

    /** Makes a saved conquest the current one. */
    @Command("conquestLoad")
    public record ConquestLoad(String name) {
    }

    @Command("conquestRename")
    public record ConquestRename(String name, String to) {
    }

    /** Moves the planeswalker to an event of the current plane, which must be conquered or beside a conquered one. */
    @Command("conquestMove")
    public record ConquestMove(int region, int row, int col) {
    }

    /**
     * Asks about the Aether of the current conquest, and with pull buys a card from it. colors holds the letters of the colours a
     * card may have, type, rarity and cmc name the mobile app's filters, and a filter left out is the mobile app's starting choice.
     */
    @Command("conquestAether")
    public record ConquestAetherAsk(@Nullable String colors, @Nullable String type, @Nullable String rarity, @Nullable String cmc, boolean pull) {
    }

    /** Asks for a page of the current conquest's collection, or of its exile: the cards whose name holds query, from offset on. */
    @Command("conquestCollection")
    public record ConquestCollectionAsk(boolean exiled, @Nullable String query, int offset) {
    }

    /** Exiles a card of the collection for shards, or with retrieve pays to take one back from exile. index and name are the card's in the page last sent. */
    @Command("conquestExile")
    public record ConquestExile(boolean retrieve, int index, String name, @Nullable String query) {
    }

    /** Travels to a plane the conquest has unlocked, or unlocks the plane with planeswalk emblems. plane is a name among those the page was sent. */
    @Command("conquestPlaneswalk")
    public record ConquestPlaneswalk(String plane) {
    }

    /** Makes one of the conquest's planeswalker cards the one that walks the planes. */
    @Command("conquestPlaneswalker")
    public record ConquestPlaneswalkerAsk(String name) {
    }

    @Command("conquestDelete")
    public record ConquestDelete(String name) {
    }

    /** Asks for a page of every card the current quest may hold, as desktop's shop lists under "See full catalog". query is part of a name or an edition's code. */
    @Command("questCatalog")
    public record QuestCatalog(String query, int offset) {
    }

    /** Buys from the current quest's shop, or with sell set, sells one of the quest's cards to it. index and name say which row of the list the page was last sent. */
    @Command("questTrade")
    public record QuestTrade(boolean sell, int index, String name, int count) {
    }

    /** Starts a duel of the current quest. index is the duel's place in the list the Quest page was last sent. */
    @Command("questDuel")
    public record QuestDuel(int index) {
    }

    /** Buys an item of the current quest's bazaar. stall and item are the names the page was sent. */
    @Command("questBazaarBuy")
    public record QuestBazaarBuy(String stall, String item) {
    }

    /**
     * What a Fantasy quest's preparation changes. plant summons the plant when value is "true". pet summons the pet of that name,
     * or none without a value. matchLength is the number of games. zeppelin flies to other challenges, and takes no value.
     */
    public enum QuestPrepareOp { plant, pet, matchLength, zeppelin }

    @Command("questPrepare")
    public record QuestPrepare(QuestPrepareOp op, @Nullable String value) {
    }

    /** Enters a draft tournament of the current quest. index is its place in the list last sent, and fee the entry fee shown. */
    @Command("questDraftEnter")
    public record QuestDraftEnter(int index, int fee) {
    }

    /** Leaves the quest's tournament, or collects its prizes once the player has no match left. keep also saves the drafted decks as an ordinary draft. */
    @Command("questDraftLeave")
    public record QuestDraftLeave(boolean keep) {
    }

    /** Spends a draft token on a new tournament. format is one of the names the tournaments were sent with. */
    @Command("questDraftToken")
    public record QuestDraftToken(String format) {
    }

    /** Moves the current quest to another world. world is one of the names the Quest page was sent. */
    @Command("questTravel")
    public record QuestTravel(String world) {
    }

    /** Unlocks a set for the current quest's format. code and price are the offer's, as the Quest page was last sent them. */
    @Command("questUnlock")
    public record QuestUnlock(String code, int price) {
    }

    /** Starts a challenge of the current quest. index is the challenge's place in the list the Quest page was last sent. */
    @Command("questChallenge")
    public record QuestChallenge(int index) {
    }

    /** Starts the puzzle saved under this file name (forge.web.puzzle). */
    @Command("puzzleStart")
    public record PuzzleStart(String file) {
    }

    /** The table's Limited switch, which only the host sets. It is the kind of event, or null for Constructed. */
    @Command("setLimited")
    public record SetLimited(@Nullable EventFormat kind) {
    }

    /** Sets up the table's event, or sets it up again. timer and grace are in seconds. */
    @Command("eventSetup")
    public record EventSetup(LimitedPoolType product, @Nullable String block, @Nullable String combo, @Nullable String edition,
            @Nullable String template, @Nullable String cube, @Nullable String theme, @Nullable String cubeId, int packs,
            int podSize, @Nullable DoublePick pickRule, int timer, int grace) {
    }

    /** Keeps a seat at the table while it sits out the next match. */
    @Command("sitOut")
    public record SitOut(int index, boolean sittingOut) {
    }

    /** Plays a past event's decks again at this table, as desktop's Load Past Event does. */
    @Command("eventHostAgain")
    public record EventHostAgain(String eventId) {
    }

    /** Deletes a past event's pools from the host's event decks. */
    @Command("eventForget")
    public record EventForget(String eventId) {
    }

    /** Whether the deck finder lists only the event's decks. */
    @Command("eventDecksOnly")
    public record EventDecksOnly(boolean on) {
    }

    /** Starts a Rogue Commander run (forge.web.rogue). deck is a name among the commanders the page was sent. */
    @Command("rogueBegin")
    public record RogueBegin(String deck, int descension) {
    }

    /**
     * Changes the Aether, the progress kept between runs. op is build (build an Aetherwork or raise its rank with Echoes), toggle
     * (switch one on or off), upgrade (buy the Aether's next upgrade) or reset (take every Aetherwork down for its Echoes). work
     * is the Aetherwork's id for build and toggle.
     */
    @Command("rogueAether")
    public record RogueAether(String op, @Nullable String work) {
    }

    /** Picks one of the nodes the run can go to next. node is its place on the path. */
    @Command("rogueSelect")
    public record RogueSelect(int node) {
    }

    /**
     * Answers the open Rogue Commander question. button counts the question's choices first and then its buttons, and picks are
     * positions among its cards.
     */
    @Command("rogueAnswer")
    public record RogueAnswer(int id, int button, @Nullable List<Integer> picks) {
    }

    /** Makes a friend's account (Forja-Mágica). Only the machine's own browser or an admin account may manage accounts. */
    @Command("accountCreate")
    public record AccountCreate(String name, String password, boolean admin) {
    }

    /** Gives an account a new password, for a friend who forgot theirs. Every login of that account ends. */
    @Command("accountReset")
    public record AccountReset(String name, String password) {
    }

    /** Takes an account off the list. Its saved data is kept on disk. */
    @Command("accountRemove")
    public record AccountRemove(String name) {
    }

    /** Lets an account manage the others, or takes that away. */
    @Command("accountAdmin")
    public record AccountAdmin(String name, boolean admin) {
    }

    /** Creates, opens or deletes a deck of the account's collection (Forja-Mágica). op is create, open or delete. name is ignored by create. */
    @Command("collectionDeck")
    public record CollectionDeck(String op, @Nullable String name) {
    }

    /** Chooses the account's starting deck by its colour, W, U, B, R or G (Forja-Mágica). An account chooses once. */
    @Command("collectionStarter")
    public record CollectionStarter(String color) {
    }

    /** Copies of one printing of a card in a trade (Forja-Mágica). */
    public record TradeCard(String name, String set, int count) {
    }

    /** Asks for what a trade with another account can hold: both collections and this account's collection decks. to is the other account's name. */
    @Command("tradeDraft")
    public record TradeDraftAsk(String to) {
    }

    /** Offers a trade to another account: cards and collection decks of this account for cards of the other. */
    @Command("tradeOffer")
    public record TradeOffer(String to, List<TradeCard> give, List<TradeCard> want, List<String> decks) {
    }

    /** Answers a trade: accept one received, or drop one (refuse it, or take back one this account made). */
    @Command("tradeAnswer")
    public record TradeAnswer(String id, String op) {
    }

    /** Opens one unopened pack of a kind from the account's stock (Forja-Mágica). Its cards join the collection. */
    @Command("collectionOpenPack")
    public record CollectionOpenPack(String kind) {
    }

    /** Changes the password of the account this browser is logged in to. Its other logins end. */
    @Command("accountPassword")
    public record AccountPassword(String current, String password) {
    }

    /** Every command record. MessageJson decodes commands by these, and the TypeScript is generated from them. */
    static final List<Class<? extends Record>> COMMANDS = MessageJson.marked(Command.class);
}
