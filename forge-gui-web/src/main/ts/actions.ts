// Every action a player can take. Only the controller turns them into messages, so renderers and screens never use the protocol

import type {
  AutoDecisionAction, CatalogueQuery, DeckOp, DeckQuery, DevAction, DeviceDeckText, EditorEdit, EventSetup, ImportCommit, PhaseType, SealedCreate, DraftStart, Send, SetSeat,
  ConquestCommanderOp, ConquestNew, EventFormat, GameType, PoolPlayMode, QuestDeckOp, QuestNew, QuestPrepareOp, YieldAction, TradeCard,
} from './protocol';

/** The seat fields its owner can change. */
type SeatChange = Omit<SetSeat, 't' | 'index'>;

export interface PageActions {
  /** A click on a card. menu means a right-click, which asks for all the card's options. x and y position that menu. */
  selectCard(key: number, menu: boolean, x: number, y: number): void;
  selectPlayer(key: number): void;
  selectStackItem(key: number): void;
  /** Pays with one colour from the mana pool. color is that colour's bit in the player's Mana property. */
  useMana(color: number): void;
  ok(): void;
  cancel(): void;
  endTurn(): void;
  /** Stops the running pass, whether it is until end of turn, until the stack clears, or until a marked step. */
  stopYield(): void;
  toggleAutoPass(): void;
  undo(): void;
  /** The host offers its saved loops and this turn's actions as a loop, then asks how many times to repeat it. */
  macroRepeat(): void;
  concede(): void;
  drawOffer(action: 'OFFER' | 'ACCEPT' | 'DECLINE'): void;
  autoDecisions(action: AutoDecisionAction, key?: string, on?: boolean): void;
  /** One of Forge's developer cheats, for the host's own seat. text is a game state to set up. */
  dev(action: DevAction, text?: string): void;
  nextGame(): void;
  quitMatch(): void;
  /** Leaves a finished match for the start page. */
  leave(): void;
  answer(requestId: number, value: unknown): void;
  toggleStop(phase: PhaseType, mine: boolean): void;
  /** Sets all the stops of one row at once. Phases not listed are turned off. With no phases, the row gets Forge's default stops. */
  setStops(mine: boolean, phases?: PhaseType[]): void;
  /** Starts or stops passing priority until this phase. */
  toggleMarker(phase: PhaseType, mine: boolean): void;
  /** Requests a card's rules text or a player's details. The answer arrives later in the model. */
  inspectCard(key: number): void;
  inspectPlayer(key: number): void;
  askStackMenu(itemKey: number): void;
  stackYield(itemKey: number, action: YieldAction): void;
  autoYieldTop(yes: boolean): void;
  say(text: string): void;
  giveSeat(from: string, to: string): void;
  dropPlayer(name: string): void;
  setSetting(key: string, value: string): void;

  /** Sets the name and avatar this browser plays under. The server refuses a name another player already has. */
  setName(name: string, avatar: number, sleeve: number | undefined): void;
  /** Opens a table against the computer, or a table others can join by link. */
  openLobby(invite: boolean): void;
  claimHost(password?: string): void;
  /** Tries again to take a seat after a join found no free seat. */
  join(): void;
  /** Sits down at another player's open table. */
  joinTable(owner: string): void;
  /** Asks for a room of this browser's own, from which it can open tables and game modes. */
  ownRoom(): void;

  limitedOpen(kind: EventFormat, resume: boolean): void;
  draftStart(d: Omit<DraftStart, 't'>): void;
  /** Picks the card at index from the pack shown in draft state step. */
  draftPick(step: number, index: number, sideboard: boolean): void;
  draftMove(index: number, sideboard: boolean): void;
  draftSave(name: string, replace: boolean): void;
  draftDiscard(): void;
  limitedLeave(): void;
  sealedCreate(c: Omit<SealedCreate, 't'>): void;
  /** Opens and closes a pool's opponents screen. */
  poolOpen(name: string): void;
  poolClose(): void;
  poolEdit(name: string): void;
  poolDelete(name: string): void;
  /** Plays a pool. mode is one, several or gauntlet. opponent counts from 0. count is the number of opponents for several. */
  poolPlay(name: string, mode: PoolPlayMode, opponent: number, count: number, games: number): void;
  gauntletNext(): void;
  gauntletRestart(): void;
  /** The Gauntlet page (gauntlet/gauntlet.tsx). commander picks Commander gauntlets. deck is a deck key from that page's list. */
  gauntletOpen(commander: boolean): void;
  gauntletLeave(): void;
  gauntletQuick(deck: string, opponents: number, kinds: string[]): void;
  gauntletResume(name: string): void;
  gauntletDelete(name: string): void;
  gauntletContest(name: string, deck?: string): void;
  /** The Puzzle page (puzzle/puzzle.tsx). file is a puzzle's file name from that page's list. */
  puzzleOpen(): void;
  /** Asks for the accounts, for a browser that manages them (Forja-Mágica). */
  accountsList(): void;
  /** Asks for the account's collection (accounts/collection.tsx). */
  collectionOpen(): void;
  /** Creates, opens or deletes a deck of the collection. */
  collectionDeck(op: 'create' | 'open' | 'delete', name?: string): void;
  /** Opens one pack of a kind from the account's stock. */
  collectionOpenPack(kind: string): void;
  /** Chooses the account's starting deck by its colour. */
  collectionStarter(color: string): void;
  /** Asks for both collections, to write a trade with another account. */
  tradeDraft(to: string): void;
  /** Offers a trade to another account. */
  tradeOffer(to: string, give: TradeCard[], want: TradeCard[], decks: string[]): void;
  /** Accepts a trade received, or drops one (refuses it, or takes it back). */
  tradeAnswer(id: string, op: 'accept' | 'drop'): void;
  accountCreate(name: string, password: string, admin: boolean): void;
  accountReset(name: string, password: string): void;
  accountRemove(name: string): void;
  accountAdmin(name: string, admin: boolean): void;
  /** Changes the password of the account this browser is logged in to. */
  accountPassword(current: string, password: string): void;
  puzzleLeave(): void;
  puzzleStart(file: string): void;
  /** The Quest page (quest/quest.tsx). */
  questOpen(): void;
  questLeave(): void;
  questNew(quest: Omit<QuestNew, 't'>): void;
  questLoad(name: string): void;
  questDelete(name: string): void;
  /** The Planar Conquest page (conquest/conquest.tsx). */
  /** The Rogue Commander page (rogue/rogue.tsx). */
  rogueOpen(): void;
  rogueLeave(): void;
  rogueAbandon(): void;
  rogueEnter(): void;
  rogueReroll(): void;
  rogueSelect(node: number): void;
  rogueAether(op: 'build' | 'toggle' | 'upgrade' | 'reset', work?: string): void;
  rogueBegin(deck: string, descension: number): void;
  rogueAnswer(id: number, button: number, picks: number[]): void;
  conquestOpen(): void;
  conquestLeave(): void;
  conquestChoices(plane: string, commander: string | null): void;
  conquestNew(conquest: Omit<ConquestNew, 't'>): void;
  conquestCommander(op: ConquestCommanderOp, name: string): void;
  conquestLoad(name: string): void;
  conquestRename(name: string, to: string): void;
  conquestDelete(name: string): void;
  conquestMove(region: number, row: number, col: number): void;
  /** Travels to an unlocked plane, or unlocks it with planeswalk emblems. */
  conquestPlaneswalk(plane: string): void;
  conquestPlaneswalker(name: string): void;
  conquestCollection(exiled: boolean, query: string, offset: number): void;
  /** Exiles a listed card, or with retrieve takes it back from exile. The server asks the player before it does. */
  conquestExile(retrieve: boolean, index: number, name: string, query: string): void;
  /** Asks about the Aether under these filters, or with pull buys a card from it. null asks for the starting filters. */
  conquestAether(filters: { colors: string; type: string; rarity: string; cmc: string } | null, pull: boolean): void;
  conquestBattle(): void;
  conquestChaos(): void;
  conquestResultSeen(): void;
  /** Creates, opens, deletes or picks a deck of the current quest. */
  questDeck(op: QuestDeckOp, name: string): void;
  questDeckRename(name: string, to: string): void;
  /** Starts the duel at this place in the page's list. */
  questDuel(index: number): void;
  /** Starts the challenge at this place in the page's list. */
  questChallenge(index: number): void;
  /** The page has shown the last duel's result. */
  questResultSeen(): void;
  /** Asks for the current quest's card shop. */
  questShop(): void;
  /** Buys, or sells, copies of the row at this place in the shop's list. */
  questTrade(sell: boolean, index: number, name: string, count: number): void;
  /** Sells every copy the quest's decks cannot use. */
  questShopSellExtras(): void;
  /** Asks for a page of every card the quest may hold. */
  questCatalog(query: string, offset: number): void;
  /** Asks for a Fantasy quest's bazaar, or buys an item of one of its stalls. */
  questBazaar(): void;
  questBazaarBuy(stall: string, item: string): void;
  /** Changes what a Fantasy quest takes into its next match. */
  questPrepare(op: QuestPrepareOp, value?: string): void;
  /** Moves the current quest to another world. */
  questTravel(world: string): void;
  /** Unlocks a set for the current quest's format, at the price the page showed. */
  questUnlock(code: string, price: number): void;
  /** Asks for the current quest's draft tournaments. */
  questDrafts(): void;
  /** Pays a tournament's fee and starts its draft. fee is the fee the page showed. */
  questDraftEnter(index: number, fee: number): void;
  /** Leaves the tournament's draft before its last pick. The fee comes back. */
  questDraftCancel(): void;
  questDraftDeck(): void;
  questDraftBegin(): void;
  questDraftNext(): void;
  /** Leaves the tournament or collects its prizes. keep also saves the drafted decks as an ordinary draft. */
  questDraftLeave(keep: boolean): void;
  questDraftToken(format: string): void;

  /** Opens a table others can join by link, then makes it a draft or sealed table. */
  openLimitedTable(kind: EventFormat): void;
  /** Sets the table's Limited mode to a kind of event, or null for Constructed. */
  setLimited(kind: EventFormat | null): void;
  eventSetup(s: Omit<EventSetup, 't'>): void;
  eventStart(): void;
  eventHostAgain(eventId: string): void;
  eventNew(): void;
  eventForget(eventId: string): void;
  eventDecksOnly(on: boolean): void;
  sitOut(index: number, sittingOut: boolean): void;
  ready(on: boolean): void;

  leaveLobby(): void;
  setFormat(format: GameType): void;
  setCardPool(cardPool: string | null): void;
  /** Requests every edition for the catalogue's set filter. The list arrives later in the model. */
  askCardSets(): void;
  /** Sets the host's deck generator options: one copy of each card, and no artifacts. */
  setDeckGen(singletons: boolean, noArtifacts: boolean): void;
  setVariant(variant: GameType, on: boolean): void;
  setArchenemy(index: number): void;
  setTeams(count: number): void;
  setTeam(index: number, team: number): void;
  setSeatExtra(index: number, section: string, choice: string): void;
  askExtraChoices(index: number, section: string): void;
  /** Sets how many seats the table has. Seats are added or removed at the end, and a seat a person holds is never removed. */
  setPlayerCount(count: number): void;
  setMatchLength(games: number): void;
  /** The table's highest Commander bracket, 1 to 4, or 5 for any. */
  setMaxBracket(bracket: number): void;
  removeSeat(index: number): void;
  /** Switches a seat between a computer player and an open seat someone can join. */
  openSeat(index: number): void;
  aiSeat(index: number): void;
  setSeat(index: number, change: SeatChange): void;
  /** Uses a card's art, cropped at offset, as a seat's sleeve. An empty key returns to the numbered sleeve. */
  setSleeveArt(index: number, key: string, offset: number): void;
  forgetSleeveArt(key: string): void;
  startMatch(spectate: boolean): void;
  /** Requests a deck's card list and statistics. They arrive later in the model. */
  askDeckDetails(key: string): void;
  /** Asks which listed decks contain a card, in the sideboard or anywhere, or contain cards from a set. */
  deckQuery(kind: DeckQuery['kind'], value: string): void;
  fetchNetDecks(): void;
  /** Searches card names for picking a card's art. The names arrive later in the model. */
  searchCards(query: string): void;
  /** Requests a card's printings. cardPool marks the printings outside it. They arrive later in the model. */
  askPrintings(name: string, cardPool?: string | null): void;
  /** Answers a question the host asked outside a match. An empty choice cancels. */
  answerHostChoice(id: number, value: number[]): void;

  /** Sets the format the start page's deck finder lists. */
  browseFormat(format: GameType): void;
  openEditor(o: { key?: string; newFormat?: GameType; seat?: number; copy?: boolean }): void;
  closeEditor(): void;
  editorUndo(): void;
  edit(e: Omit<EditorEdit, 't'>): void;
  renameDeck(name: string): void;
  setCheck(format: GameType, cardPool: string | null, unrestricted: boolean): void;
  deckOp(op: DeckOp): void;
  /** Deletes one of your own decks by its finder key. */
  deleteDeck(key: string): void;
  favouriteDeck(key: string, on: boolean): void;
  queryCatalogue(q: Omit<CatalogueQuery, 't' | 'request'>): void;
  readImport(text: string, format: GameType, cardPool: string | null, unrestricted: boolean): void;
  fetchImport(url: string): void;
  commitImport(c: Omit<ImportCommit, 't'>): void;
  /** Saves the deck in a .dck file under the format, without the importer. clash says what to do if the name is taken. */
  addDeckFile(text: string, format: GameType, clash?: 'replace' | 'keep'): void;
  deviceDecks(decks: DeviceDeckText[]): void;
}

/** The numbers of the newest catalogue and import queries. An answer to an older query has a lower number and is dropped. */
export const asked = { catalogue: 0, import: 0 };

export interface Actions extends PageActions {}

export function createActions(send: Send): PageActions {
  return {
    selectCard: (key, menu, x, y) => send({ t: 'selectCard', key, menu, x: Math.round(x), y: Math.round(y) }),
    selectPlayer: key => send({ t: 'selectPlayer', key }),
    selectStackItem: key => send({ t: 'selectStackItem', key }),
    useMana: color => send({ t: 'useMana', color }),
    ok: () => send({ t: 'ok' }),
    cancel: () => send({ t: 'cancel' }),
    endTurn: () => send({ t: 'endTurn' }),
    stopYield: () => send({ t: 'stopYield' }),
    toggleAutoPass: () => send({ t: 'autoPass' }),
    undo: () => send({ t: 'undo' }),
    macroRepeat: () => send({ t: 'macroRepeat' }),
    concede: () => send({ t: 'concede' }),
    drawOffer: action => send({ t: 'drawOffer', action }),
    autoDecisions: (action, key, on = false) => send({ t: 'autoDecisions', action, key, on }),
    dev: (action, text) => send({ t: 'dev', action, text }),
    nextGame: () => send({ t: 'nextGame', decision: 'CONTINUE' }),
    quitMatch: () => send({ t: 'nextGame', decision: 'QUIT' }),
    leave: () => send({ t: 'leave' }),
    answer: (id, value) => send({ t: 'reply', id, value }),
    toggleStop: (phase, mine) => send({ t: 'toggleStop', phase, mine }),
    setStops: (mine, phases) => send({ t: 'setStops', mine, phases }),
    toggleMarker: (phase, mine) => send({ t: 'toggleMarker', phase, mine }),
    inspectCard: key => send({ t: 'detail', key }),
    inspectPlayer: key => send({ t: 'playerDetail', key }),
    askStackMenu: key => send({ t: 'stackMenu', key }),
    stackYield: (key, action) => send({ t: 'stackYield', key, action }),
    autoYieldTop: yes => send({ t: 'autoYieldTop', yes }),
    say: text => send({ t: 'chat', text }),
    giveSeat: (from, to) => send({ t: 'giveSeat', from, to }),
    dropPlayer: name => send({ t: 'dropPlayer', name }),
    setSetting: (key, value) => send({ t: 'setSetting', key, value }),
    setName: (name, avatar, sleeve) => send({ t: 'setName', name, avatar, sleeve }),
    openLobby: invite => send({ t: invite ? 'invite' : 'lobby' }),
    claimHost: (password?: string) => send({ t: 'claimHost', password }),
    join: () => send({ t: 'join' }),
    joinTable: owner => send({ t: 'joinTable', owner }),
    ownRoom: () => send({ t: 'ownRoom' }),
    leaveLobby: () => send({ t: 'leaveLobby' }),
    openLimitedTable: kind => send({ t: 'invite', limited: kind }),
    setLimited: kind => send(kind ? { t: 'setLimited', kind } : { t: 'setLimited' }),
    eventSetup: s => send({ t: 'eventSetup', ...s }),
    eventStart: () => send({ t: 'eventStart' }),
    eventHostAgain: eventId => send({ t: 'eventHostAgain', eventId }),
    eventNew: () => send({ t: 'eventNew' }),
    eventForget: eventId => send({ t: 'eventForget', eventId }),
    eventDecksOnly: on => send({ t: 'eventDecksOnly', on }),
    sitOut: (index, sittingOut) => send({ t: 'sitOut', index, sittingOut }),
    ready: on => send({ t: 'ready', ready: on }),
    limitedOpen: (kind, resume) => send({ t: 'limitedOpen', kind, resume }),
    draftStart: d => send({ t: 'draftStart', ...d }),
    draftPick: (step, index, sideboard) => send({ t: 'draftPick', step, index, sideboard }),
    draftMove: (index, sideboard) => send({ t: 'draftMove', index, sideboard }),
    draftSave: (name, replace) => send({ t: 'draftSave', name, replace }),
    draftDiscard: () => send({ t: 'draftDiscard' }),
    limitedLeave: () => send({ t: 'limitedLeave' }),
    sealedCreate: c => send({ t: 'sealedCreate', ...c }),
    poolOpen: name => send({ t: 'poolOpen', name }),
    poolClose: () => send({ t: 'poolClose' }),
    poolEdit: name => send({ t: 'poolEdit', name }),
    poolDelete: name => send({ t: 'poolDelete', name }),
    poolPlay: (name, mode, opponent, count, games) => send({ t: 'poolPlay', name, mode, opponent, count, games }),
    gauntletNext: () => send({ t: 'gauntletNext' }),
    gauntletRestart: () => send({ t: 'gauntletRestart' }),
    gauntletOpen: commander => send({ t: 'gauntletOpen', commander }),
    gauntletLeave: () => send({ t: 'gauntletLeave' }),
    gauntletQuick: (deck, opponents, kinds) => send({ t: 'gauntletQuick', deck, opponents, kinds }),
    gauntletResume: name => send({ t: 'gauntletResume', name }),
    gauntletDelete: name => send({ t: 'gauntletDelete', name }),
    gauntletContest: (name, deck) => send(deck ? { t: 'gauntletContest', name, deck } : { t: 'gauntletContest', name }),
    puzzleOpen: () => send({ t: 'puzzleOpen' }),
    accountsList: () => send({ t: 'accountsList' }),
    collectionOpen: () => send({ t: 'collectionOpen' }),
    collectionDeck: (op, name) => send({ t: 'collectionDeck', op, name }),
    collectionOpenPack: kind => send({ t: 'collectionOpenPack', kind }),
    collectionStarter: color => send({ t: 'collectionStarter', color }),
    tradeDraft: to => send({ t: 'tradeDraft', to }),
    tradeOffer: (to, give, want, decks) => send({ t: 'tradeOffer', to, give, want, decks }),
    tradeAnswer: (id, op) => send({ t: 'tradeAnswer', id, op }),
    accountCreate: (name, password, admin) => send({ t: 'accountCreate', name, password, admin }),
    accountReset: (name, password) => send({ t: 'accountReset', name, password }),
    accountRemove: name => send({ t: 'accountRemove', name }),
    accountAdmin: (name, admin) => send({ t: 'accountAdmin', name, admin }),
    accountPassword: (current, password) => send({ t: 'accountPassword', current, password }),
    puzzleLeave: () => send({ t: 'puzzleLeave' }),
    puzzleStart: file => send({ t: 'puzzleStart', file }),
    questOpen: () => send({ t: 'questOpen' }),
    questLeave: () => send({ t: 'questLeave' }),
    questNew: quest => send({ t: 'questNew', ...quest }),
    questLoad: name => send({ t: 'questLoad', name }),
    questDelete: name => send({ t: 'questDelete', name }),
    rogueOpen: () => send({ t: 'rogueOpen' }),
    rogueLeave: () => send({ t: 'rogueLeave' }),
    rogueAbandon: () => send({ t: 'rogueAbandon' }),
    rogueEnter: () => send({ t: 'rogueEnter' }),
    rogueReroll: () => send({ t: 'rogueReroll' }),
    rogueSelect: node => send({ t: 'rogueSelect', node }),
    rogueAether: (op, work) => send({ t: 'rogueAether', op, work }),
    rogueBegin: (deck, descension) => send({ t: 'rogueBegin', deck, descension }),
    rogueAnswer: (id, button, picks) => send({ t: 'rogueAnswer', id, button, picks }),
    conquestOpen: () => send({ t: 'conquestOpen' }),
    conquestLeave: () => send({ t: 'conquestLeave' }),
    conquestChoices: (plane, commander) => send({ t: 'conquestChoices', plane, commander: commander ?? undefined }),
    conquestNew: conquest => send({ t: 'conquestNew', ...conquest }),
    conquestCommander: (op, name) => send({ t: 'conquestCommander', op, name }),
    conquestLoad: name => send({ t: 'conquestLoad', name }),
    conquestRename: (name, to) => send({ t: 'conquestRename', name, to }),
    conquestDelete: name => send({ t: 'conquestDelete', name }),
    conquestAether: (filters, pull) => send({ t: 'conquestAether', ...(filters ?? {}), pull }),
    conquestCollection: (exiled, query, offset) => send({ t: 'conquestCollection', exiled, query, offset }),
    conquestExile: (retrieve, index, name, query) => send({ t: 'conquestExile', retrieve, index, name, query }),
    conquestPlaneswalk: plane => send({ t: 'conquestPlaneswalk', plane }),
    conquestPlaneswalker: name => send({ t: 'conquestPlaneswalker', name }),
    conquestMove: (region, row, col) => send({ t: 'conquestMove', region, row, col }),
    conquestBattle: () => send({ t: 'conquestBattle' }),
    conquestChaos: () => send({ t: 'conquestChaos' }),
    conquestResultSeen: () => send({ t: 'conquestResultSeen' }),
    questDeck: (op, name) => send({ t: 'questDeck', op, name }),
    questDeckRename: (name, to) => send({ t: 'questDeckRename', name, to }),
    questDuel: index => send({ t: 'questDuel', index }),
    questChallenge: index => send({ t: 'questChallenge', index }),
    questResultSeen: () => send({ t: 'questResultSeen' }),
    questShop: () => send({ t: 'questShop' }),
    questTrade: (sell, index, name, count) => send({ t: 'questTrade', sell, index, name, count }),
    questShopSellExtras: () => send({ t: 'questShopSellExtras' }),
    questCatalog: (query, offset) => send({ t: 'questCatalog', query, offset }),
    questBazaar: () => send({ t: 'questBazaar' }),
    questBazaarBuy: (stall, item) => send({ t: 'questBazaarBuy', stall, item }),
    questPrepare: (op, value) => send({ t: 'questPrepare', op, value }),
    questTravel: world => send({ t: 'questTravel', world }),
    questUnlock: (code, price) => send({ t: 'questUnlock', code, price }),
    questDrafts: () => send({ t: 'questDrafts' }),
    questDraftEnter: (index, fee) => send({ t: 'questDraftEnter', index, fee }),
    questDraftCancel: () => send({ t: 'questDraftCancel' }),
    questDraftDeck: () => send({ t: 'questDraftDeck' }),
    questDraftBegin: () => send({ t: 'questDraftBegin' }),
    questDraftNext: () => send({ t: 'questDraftNext' }),
    questDraftLeave: keep => send({ t: 'questDraftLeave', keep }),
    questDraftToken: format => send({ t: 'questDraftToken', format }),
    setFormat: format => send({ t: 'setFormat', format }),
    setVariant: (variant, on) => send({ t: 'setVariant', variant, on }),
    setArchenemy: index => send({ t: 'setArchenemy', index }),
    setTeams: count => send({ t: 'setTeams', count }),
    setTeam: (index, team) => send({ t: 'setTeam', index, team }),
    setSeatExtra: (index, section, choice) => send({ t: 'setSeatExtra', index, section, choice }),
    askExtraChoices: (index, section) => send({ t: 'extraChoices', index, section }),
    setCardPool: cardPool => send(cardPool ? { t: 'setCardPool', cardPool } : { t: 'setCardPool' }),
    askCardSets: () => send({ t: 'cardSets' }),
    setDeckGen: (singletons, noArtifacts) => send({ t: 'setDeckGen', singletons, noArtifacts }),
    setPlayerCount: count => send({ t: 'setPlayerCount', count }),
    setMatchLength: games => send({ t: 'setMatchLength', games }),
    setMaxBracket: bracket => send({ t: 'setMaxBracket', bracket }),
    removeSeat: index => send({ t: 'removeSeat', index }),
    openSeat: index => send({ t: 'openSeat', index }),
    aiSeat: index => send({ t: 'aiSeat', index }),
    setSeat: (index, change) => send({ t: 'setSeat', index, ...change }),
    setSleeveArt: (index, key, offset) => send({ t: 'sleeveArt', index, key, offset }),
    forgetSleeveArt: key => send({ t: 'forgetSleeveArt', key }),
    startMatch: spectate => send({ t: 'start', spectate }),
    askDeckDetails: key => send({ t: 'deckDetails', key }),
    deckQuery: (kind, value) => send({ t: 'deckQuery', kind, value }),
    fetchNetDecks: () => send({ t: 'netDecks' }),
    searchCards: query => send({ t: 'cardSearch', query }),
    askPrintings: (name, cardPool) => send(cardPool ? { t: 'printings', name, cardPool } : { t: 'printings', name }),
    browseFormat: format => send({ t: 'browseFormat', format }),
    openEditor: o => send({ t: 'editorOpen', ...o, copy: !!o.copy }),
    closeEditor: () => send({ t: 'editorClose' }),
    editorUndo: () => send({ t: 'editorUndo' }),
    edit: e => send({ t: 'editorEdit', ...e }),
    renameDeck: name => send({ t: 'editorRename', name }),
    setCheck: (format, cardPool, unrestricted) => send(cardPool ? { t: 'editorCheck', format, cardPool, unrestricted } : { t: 'editorCheck', format, unrestricted }),
    deckOp: op => send({ t: 'editorDeck', op }),
    deleteDeck: key => send({ t: 'deckDelete', key }),
    favouriteDeck: (key, on) => send({ t: 'deckFavourite', key, on }),
    queryCatalogue: q => send({ t: 'catalogue', request: ++asked.catalogue, ...q }),
    readImport: (text, format, cardPool, unrestricted) => {
      const request = ++asked.import;
      send(cardPool ? { t: 'importRead', request, text, format, cardPool, unrestricted } : { t: 'importRead', request, text, format, unrestricted });
    },
    fetchImport: url => send({ t: 'importFetch', request: ++asked.import, url }),
    commitImport: c => send({ t: 'importCommit', ...c }),
    addDeckFile: (text, format, clash) => send({ t: 'deckFile', text, format, clash }),
    deviceDecks: decks => send({ t: 'deviceDecks', decks }),
    answerHostChoice: (id, value) => send({ t: 'hostChoice', id, value }),
  };
}
