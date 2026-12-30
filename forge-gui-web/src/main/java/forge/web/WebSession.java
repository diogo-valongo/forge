package forge.web;

import com.google.gson.JsonObject;
import forge.deck.DeckGroup;
import forge.game.GameType;
import forge.gamemodes.match.GameLobby.GameLobbyData;
import forge.gamemodes.match.NextGameDecision;
import forge.gamemodes.net.EventFormat;
import forge.gamemodes.match.LobbySlotType;
import forge.gamemodes.net.server.FServerManager;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.LogSafe;
import forge.util.ThreadScope;
import forge.util.storage.IStorage;
import forge.web.deck.CardCatalog;
import forge.web.deck.DeckCatalog;
import forge.web.deck.DeckWorkspace;
import forge.web.images.SkinSprites;
import forge.web.limited.Draft;
import forge.web.limited.EventSeat;
import forge.web.limited.OfflineDraft;
import forge.web.limited.OfflinePools;
import forge.web.limited.OfflineLimited;
import forge.web.gauntlet.WebGauntlet;
import forge.web.puzzle.WebPuzzle;
import forge.web.conquest.WebConquest;
import forge.web.rogue.WebRogue;
import forge.web.accounts.AccountDecks;
import forge.web.accounts.Logins;
import forge.web.accounts.Rewards;
import forge.web.accounts.WebAccounts;
import forge.web.accounts.WebCollection;
import forge.web.quest.WebQuest;
import forge.web.lobby.Lobby;
import forge.web.lobby.LobbyFormats;
import forge.web.match.NetplaySeat;
import forge.web.match.WebGuiGame;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.Commands.Handler;
import forge.web.protocol.FromBrowser.*;
import forge.web.protocol.ToBrowser.*;
import forge.web.protocol.MessageJson;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * One browser's session. Its current place is one {@link Stage}, which changes only through {@link #move}, apart from the session closing. Stages include the menu,
 * the table and a match. The session holds or gives up the host's seat, shows a browser that connects again the place it left, and
 * passes each message to the part that handles it.
 */
public final class WebSession implements IHasForgeLog {
    private static final int CARD_SEARCH_LIMIT = 60;
    /** Chat is shown to every player, so a message is limited to a length that a chat box can hold. */
    private static final int MOST_CHAT_CHARS = 500;
    /** Long enough for any name a player types, short enough to fit on a seat plate. */
    static final int MAX_NAME_LENGTH = 24;
    /** What wrong host passwords are counted under. */
    private static final String HOST_PASSWORD = "host-password";
    private static final AtomicInteger SESSIONS = new AtomicInteger();
    /** The commands the session handles itself. The rest belong to the table, the deck editor, the Limited pages or the match. */
    public static final Commands<WebSession> COMMANDS = new Commands<WebSession>()
            .on(PageError.class, (s, ch, e) -> netLog.warn("Page error for {}: {}", s.label(), LogSafe.forLog(e.text(), 1500)))
            .on(SetName.class, (s, ch, n) -> s.rename(ch, n.name(), n.avatar(), n.sleeve()))
            // A join that found no seat leaves the browser on the waiting page, which offers to try again
            .on(Plain.join, (s, ch, c) -> s.joinHostGame())
            .on(JoinTable.class, (s, ch, j) -> s.joinTable(ch, j.owner()))
            .on(Plain.ownRoom, (s, ch, c) -> s.ownRoom(ch))
            .on(ClaimHost.class, (s, ch, c) -> s.claimHost(ch, c.password()))
            // Opening a game connects a client to the server, which is done on the host UI thread
            .on(Plain.lobby, (s, ch, c) -> s.ui.invokeInEdtLater(() -> s.openLobby(ch, false, null)))
            .on(Invite.class, (s, ch, i) -> s.ui.invokeInEdtLater(() -> s.openLobby(ch, true, i.limited())))
            .on(Plain.leaveLobby, (s, ch, c) -> s.ui.invokeInEdtLater(s::leaveLobby))
            .on(GiveSeat.class, host((s, ch, g) -> s.sessions.giveSeat(s, g.from(), g.to())))
            .on(DropPlayer.class, host((s, ch, d) -> s.sessions.dropPlayer(s, d.name())))
            .on(Say.class, (s, ch, say) -> {
                final String text = say.text();
                if (text != null && !text.isBlank()) {
                    s.sessions.say(s, text.length() > MOST_CHAT_CHARS ? text.substring(0, MOST_CHAT_CHARS) : text);
                }
            })
            // One set of host questions serves each room, so only its owner's browser may answer them
            .on(HostChoiceAnswer.class, host((s, ch, a) -> s.ui.hostQuestions().answer(a.id(), a.value())))
            // Finding the external address is a web request, so it cannot run on the socket thread
            .on(Plain.addresses, main((s, ch, c) -> s.ui.runBackgroundTask("Addresses", () -> ch.send(new Addresses(s.sessions.inviteUrls())))))
            .on(Plain.cardSets, (s, ch, c) -> ch.send(CardCatalog.sets()))
            .on(SearchCards.class, (s, ch, q) -> s.decks.inTurn(() -> ch.send(new CardSearch(CardCatalog.searchCardNames(q.query(), CARD_SEARCH_LIMIT)))))
            .on(AskPrintings.class, (s, ch, a) -> s.decks.inTurn(() -> ch.send(new Printings(a.name(), CardCatalog.printings(a.name(),
                    a.cardPool() == null ? null : FModel.getFormats().getFormat(a.cardPool()))))))
            // Starting a match can ask host questions, so it runs on the host UI thread and never blocks a socket thread
            .on(Start.class, (s, ch, st) -> s.ui.invokeInEdtLater(() -> s.start(ch, st)))
            .on(Plain.leave, (s, ch, c) -> s.ui.invokeInEdtLater(s::leave))
            .on(LimitedOpen.class, WebSession::openLimited)
            .on(Plain.limitedLeave, (s, ch, c) -> s.atPool(e -> new Menu()))
            .on(Plain.poolClose, (s, ch, c) -> s.atPool(e -> new Event(e.kind(), null)))
            .on(PoolOpen.class, (s, ch, o) -> s.atPool(e -> new Event(e.kind(), o.name())))
            .on(DraftMove.class, (s, ch, m) -> {
                final Draft draft = s.draft();
                if (draft != null) {
                    draft.move(m.index(), m.sideboard());
                }
            })
            .on(DraftPick.class, (s, ch, p) -> {
                final Draft draft = s.draft();
                if (draft != null) {
                    draft.pick(p.step(), p.index(), p.sideboard());
                }
            })
            // A cheat asks its questions as the game does and waits for the answers, so it runs on its own thread
            .on(Dev.class, main((s, ch, d) -> {
                if (s.stage instanceof Playing playing) {
                    s.ui.runBackgroundTask("Dev mode", () -> DevMode.run(s.local, playing.gui(), d, ch));
                }
            }))
            // A setting changed before a match is used to set up the match. During a match the game is told as well
            .on(SetSetting.class, (s, ch, set) -> {
                if (s.stage instanceof Playing p) {
                    p.gui().setSetting(set);
                } else {
                    // The host's settings are Forge's preferences, which are written on the host UI thread
                    s.ui.invokeInEdtLater(() -> Options.set(s.settings, null, set.key(), set.value()));
                }
            })
            .on(SetStops.class, (s, ch, stops) -> {
                if (s.stage instanceof Playing p) {
                    p.gui().setStops(stops);
                } else {
                    s.ui.invokeInEdtLater(() -> Options.setStops(s.settings, stops.mine(), stops.phases()));
                }
            });
    private final Lobby lobby;
    /** The deck editor and importer. They open beside the menu or the table and are not a stage of their own. */
    private final DeckWorkspace decks;
    private final WebGuiBase ui;
    private final WebHub sessions;
    /** True for the browser that claimed the host's seat, which plays with Forge's own data. */
    private volatile boolean main;
    /** The room of a player without the host's seat, or null until they have one (Forja-Mágica). */
    private volatile Room own;
    /** The owner of the table where this session sits as a guest, or null. Whoever has a room is a guest too while at another's table. */
    private volatile WebSession at;
    /** The owner whose next table this session goes back to by itself, because it was at the one that closed. */
    private volatile WebSession following;
    /** Whether this browser is on the machine running the server. It takes the host's seat without the host password. */
    private final boolean onThisMachine;
    private final NetplaySeat local = new NetplaySeat();
    private volatile BrowserChannel browser;
    private volatile Stage stage = new Menu();
    /** This player's settings: a guest's own, or the host's, which are Forge's preferences. */
    private volatile PlayerSettings settings = PlayerSettings.fresh();
    /** The name this browser chose to play under. Null until it chooses one. */
    private volatile String name;
    /** The avatar chosen next to the name, held here before any seat exists. Null until it chooses one. */
    private volatile Integer avatar;
    /** A guest's last chosen sleeve, from its browser. Null until it chooses one, and the seat then keeps the sleeve it was given. */
    private volatile Integer sleeve;
    private final OfflineLimited limited;
    private final WebGauntlet gauntlet;
    private final WebPuzzle puzzle;
    private final WebQuest quest;
    private final WebConquest conquest;
    private final WebRogue rogue;
    /** The account this browser is logged in to, or null for a browser let in by the link's token (Forja-Mágica). */
    private volatile Logins.Who who;
    private final WebAccounts accounts;
    private final WebCollection collection;
    private final EventSeat eventSeat;
    private final TableCommands table;
    /**
     * Tells sessions apart. A browser that is moved to another session, such as a seat handed over, sees the number change. The log also uses it,
     * because the player may have no name yet, or the same name as another.
     */
    private final int number = SESSIONS.incrementAndGet();
    /** When the browser last left, or 0 if it has never left. */
    private volatile long leftAt;

    /** Where the browser is. Each stage holds only what exists at that stage. */
    public sealed interface Stage permits Menu, Opening, Setup, Event, Playing, GauntletPage, PuzzlePage, QuestPage, ConquestPage, RoguePage { }

    /** The start page. For a guest, this is waiting for the host to open a game. */
    public record Menu() implements Stage { }

    /** Taking a seat. The table is built while the browser waits, and nothing may change it until the seat is taken. */
    record Opening() implements Stage { }

    /** Match setup, at a seat whose GUI the match will be played through. Invited means others can join. */
    public record Setup(WebGuiGame gui, boolean invited) implements Stage { }

    /** The Limited pages for a kind of event: the saved pools and the setup form. When pool is not null, that pool's opponents screen is shown. */
    public record Event(EventFormat kind, String pool) implements Stage {
        public IStorage<DeckGroup> storage() {
            return OfflinePools.storage(kind);
        }

        public GameType type() {
            return kind == EventFormat.BOOSTER_DRAFT ? GameType.Draft : GameType.Sealed;
        }
    }

    /** The Gauntlet page (forge.web.gauntlet), for constructed or Commander gauntlets against the computer. */
    public record GauntletPage(boolean commander) implements Stage { }

    /** The Puzzle page (forge.web.puzzle). */
    public record PuzzlePage() implements Stage { }

    /** The Planar Conquest page (forge.web.conquest, Forja-Mágica). */
    public record ConquestPage() implements Stage { }

    /** The Rogue Commander page (forge.web.rogue, Forja-Mágica). */
    public record RoguePage() implements Stage { }

    /** The Quest page (forge.web.quest). */
    public record QuestPage() implements Stage { }

    /** In a match, playing it or watching the computer play it. back is where leaving returns to: a pool, or null for the table. */
    public record Playing(WebGuiGame gui, boolean invited, boolean spectating, Stage back) implements Stage { }

    /** This session's name in the log. */
    String label() {
        final String who = playerName();
        return "#" + number + " " + (StringUtils.isBlank(who) ? "unnamed" : who);
    }

    /** How long the browser was gone before it came back just now, or -1 on its first connection. */
    long secondsAway() {
        final long left = leftAt;
        return left == 0 ? -1 : (System.currentTimeMillis() - left) / 1000;
    }

    WebSession(final WebGuiBase ui, final WebHub sessions, final boolean onThisMachine) {
        this.onThisMachine = onThisMachine;
        this.ui = ui;
        this.sessions = sessions;
        final Map<String, DeckCatalog.OnDevice> device = new ConcurrentHashMap<>();
        this.lobby = new Lobby(local, () -> !keepsDecks(), device, ui);
        this.decks = new DeckWorkspace(lobby, ui, this::keepsDecks, () -> main, () -> stage instanceof Setup, device);
        this.limited = new OfflineLimited(this, ui, lobby, decks, local);
        this.gauntlet = new WebGauntlet(this, ui, local, device);
        this.puzzle = new WebPuzzle(this, ui, local);
        this.quest = new WebQuest(this, ui, decks, local);
        this.conquest = new WebConquest(this, ui, decks, local);
        this.rogue = new WebRogue(this, ui, local);
        this.accounts = new WebAccounts(sessions.logins(), onThisMachine, () -> who);
        this.collection = new WebCollection(sessions.logins().accounts(), this::account, this::keepsDecks, decks);
        decks.useCollection(collection::collection);
        this.eventSeat = new EventSeat(this, ui, lobby, decks, local, this::tableHere, () -> sessions.seatsChanged(owner()));
        this.table = new TableCommands(this, lobby, decks, limited, ui, sessions);
    }

    /** The account the browser arrived logged in to. A logged-in player plays under the account's name (Forja-Mágica). */
    void loggedIn(final Logins.Who login) {
        who = login;
        if (login != null) {
            name = login.account().name();
        }
    }

    /** The account this browser is logged in to, as it is now, or null. */
    public forge.web.accounts.Accounts.Account account() {
        return accounts.current();
    }

    /** Takes the host's seat. Host dialogs go to whoever holds the seat, so they are sent to this session. */
    void becomeHost() {
        // The host plays with Forge's decks, so a logged-in host gets their account's own decks (Forja-Mágica)
        AccountDecks.use(sessions.logins().accounts(), account());
        main = true;
        settings = PlayerSettings.saved();
        ui.setNoticeSink(notice -> {
            final BrowserChannel b = browser;
            if (b != null) {
                b.send(notice);
            }
        });
    }

    /** Gives up the host's seat, which another browser may then take. */
    void loseHost() {
        AccountDecks.use(sessions.logins().accounts(), null);
        main = false;
        settings = PlayerSettings.fresh();
        local.disownServer();
    }

    /** Moves into a room, from which the player opens tables and game modes with their own data (Forja-Mágica). */
    void takeRoom(final Room room) {
        local.useServer(room.server());
        settings = PlayerSettings.of(room);
        room.setNoticeSink(notice -> {
            final BrowserChannel b = browser;
            if (b != null) {
                b.send(notice);
            }
        });
        own = room;
    }

    boolean hasRoom() {
        return own != null;
    }

    /** Ends what the room is doing and gives it up. The browser, if there is one, is then a guest without a room. */
    void closeRoom() {
        final Room room = own;
        if (room == null) {
            return;
        }
        shutdown();
        own = null;
        settings = PlayerSettings.fresh();
        local.useServer(FServerManager.getInstance());
    }

    /** Stops the server of a room whose player is away and has no game. It starts again with the next table. */
    void restRoom() {
        inRoom(local::shutdown);
    }

    /** Runs work for this session's player. Every call from outside the session's own threads comes through here. */
    private void inRoom(final Runnable work) {
        ThreadScope.run(own, work);
    }

    /** Whether this session may open tables and game modes now: it has the host's seat or a room, and is not a guest at another table. */
    private boolean isHost() {
        return (main || own != null) && at == null;
    }

    /** Whether this player's decks are saved on the server. Those of a player with no account are saved in the browser, even with a room. */
    public boolean keepsDecks() {
        return main || own != null && account() != null;
    }

    /** The owner of the table where this session sits as a guest, or null. */
    WebSession at() {
        return at;
    }

    /** The owner of this session's table: another player when it sits as a guest. */
    private WebSession owner() {
        final WebSession there = at;
        return there != null ? there : this;
    }

    private ServerGameLobby tableHere() {
        return owner().local.hostedLobby();
    }

    /** This session's table as others see it, or null when it has none that others may join. */
    OpenTable openTable() {
        final Stage now = stage;
        final ServerGameLobby table = local.hostedLobby();
        if (table == null || !invited(now) || playerName() == null) {
            return null;
        }
        int free = 0;
        for (int i = 0; i < table.getNumberOfSlots(); i++) {
            if (table.getSlot(i).getType() == LobbySlotType.OPEN) {
                free++;
            }
        }
        final GameLobbyData data = table.getData();
        final GameType type = data != null && data.isLimitedMode() ? data.getLimitedType() == null ? GameType.Draft : data.getLimitedType()
                : table.getFormatChoice() instanceof GameType t ? t : GameType.Constructed;
        return new OpenTable(playerName(), avatarIndex(), now instanceof Playing, free, table.getNumberOfSlots(), type.toString());
    }

    /** Whether the owner's next table takes this session without asking. A browser with no room waits for the host's table. */
    boolean waitsFor(final WebSession owner) {
        return following == owner || !main && own == null && owner == sessions.host();
    }

    /**
     * Whether this browser may ask for the host's seat, which plays with the data of the server's owner. Once the server has accounts, a guest
     * elsewhere plays in a room of their own instead, unless the owner set a host password to give out (Forja-Mágica).
     */
    private boolean mayClaimHost() {
        return onThisMachine || accounts.manages() || ServerControl.hostPasswordSet() || sessions.logins().accounts().isEmpty();
    }

    private boolean needsHostPassword() {
        // An admin account may manage the accounts, so it may hold the host's seat as well (Forja-Mágica)
        return !onThisMachine && !accounts.manages() && ServerControl.hostPasswordSet();
    }

    /** Where the browser is. Only {@link #move} changes it, apart from the session closing. */
    public Stage stage() {
        return stage;
    }

    /** Whether this browser is on the machine running the server. */
    boolean onThisMachine() {
        return onThisMachine;
    }

    /** Whether this session is holding a game open. This keeps the host's seat reserved. */
    boolean hasGame() {
        final Stage now = stage;
        return now instanceof Setup || now instanceof Event || now instanceof Playing || now instanceof GauntletPage || now instanceof PuzzlePage || now instanceof QuestPage
                || now instanceof ConquestPage || now instanceof RoguePage;
    }

    /** Moves to the next stage only if the browser is still at the stage the caller saw. The old GUI is closed unless the new stage keeps it. */
    public synchronized boolean move(final Stage from, final Stage next) {
        if (stage != from) {
            return false;
        }
        stage = next;
        if (next instanceof Menu) {
            at = null;
        } else if (at == null) {
            following = null;
        }
        netLog.info("{}: {} to {}", label(), from.getClass().getSimpleName(), next.getClass().getSimpleName());
        final WebGuiGame old = guiOf(from);
        if (old != null && old != guiOf(next)) {
            old.close();
        }
        if (next instanceof Playing p && p.back() != null && !p.spectating() && !(p.back() instanceof PuzzlePage) && p.gui() != old) {
            payModePacks(p);
        }
        tell(hello());
        // The panel of who is here shows every stage: waiting, joining, at a table or playing
        sessions.announcePresence();
        return true;
    }

    private static WebGuiGame guiOf(final Stage stage) {
        if (stage instanceof Setup s) {
            return s.gui();
        }
        return stage instanceof Playing p ? p.gui() : null;
    }

    /** The host's seat was freed or taken, so a waiting browser is told again what it may do. */
    void hostSeatChanged() {
        if (!main && own == null) {
            tell(hello());
        }
    }

    void tellHello() {
        tell(hello());
    }

    public PlayerSettings settings() {
        return settings;
    }

    /** The saved player name belongs to the host, so only a host that has not chosen a name plays under it. */
    public String playerName() {
        final String chosen = name;
        return chosen != null || !main ? chosen : FModel.programPreferences().getPref(FPref.PLAYER_NAME);
    }

    Lobby lobby() {
        return lobby;
    }

    NetplaySeat local() {
        return local;
    }

    EventSeat eventSeat() {
        return eventSeat;
    }

    public boolean attached() {
        return browser != null;
    }

    public BrowserChannel browser() {
        return browser;
    }

    /** Whether this guest holds a seat at the host's table. It keeps the seat while its browser is gone. */
    boolean seatedAsGuest() {
        final Stage now = stage;
        return at != null && (now instanceof Setup || now instanceof Playing p && p.invited());
    }

    /** Whether this browser may open tables and game modes now. It can before it opens a table, unlike {@link NetplaySeat#isHost}. */
    public boolean hosting() {
        return isHost();
    }

    /** The avatar chosen on the start page. The first avatar until one is chosen. */
    public int avatarIndex() {
        final Integer face = avatar;
        return face == null ? 0 : face;
    }

    /** What this session is doing, for the panel that says who is here. */
    Doing doing() {
        final Stage now = stage;
        if (now instanceof Playing p) {
            return p.spectating() ? Doing.watching : Doing.playing;
        }
        if (now instanceof Setup) {
            return Doing.table;
        }
        return now instanceof Opening ? Doing.joining : Doing.waiting;
    }

    public void tell(final Record message) {
        final BrowserChannel b = browser;
        if (b != null) {
            b.send(message);
        }
    }

    /** Shows the browser the game that a match is played through, when a browser is attached. */
    public void attach(final WebGuiGame gui) {
        final BrowserChannel b = browser;
        if (b != null) {
            gui.attach(b);
        }
    }

    /** A browser connected, for the first time or again. It is shown the place that its stage records. */
    void connected(final BrowserChannel channel) {
        inRoom(() -> connectedInRoom(channel));
    }

    private synchronized void connectedInRoom(final BrowserChannel channel) {
        final BrowserChannel previous = browser;
        browser = channel;
        decks.attach(channel);
        final Stage now = stage;
        if (previous != null) {
            // Another tab of this browser took over, so the old tab must not act for this seat
            previous.close();
            if (now instanceof Playing p) {
                p.gui().detach(previous);
            }
        }
        channel.send(hello());
        // These are the same for the whole run, so a browser gets them once instead of with every table change
        channel.send(new Formats(LobbyFormats.choices()));
        if (main || own != null) {
            ui.hostQuestions().replay(channel::send);
        }
        decks.reconnected(channel);
        if (now instanceof Playing p) {
            p.gui().attach(channel);
            limited.resendResult(channel);
            gauntlet.resendResult(channel);
        } else if (now instanceof Setup) {
            // Match setup is drawn from the table, and only these messages describe the table
            lobby.queueDecks(channel, decks::inTurn);
            lobby.sendState(channel);
            if (isHost() && lobby.events().settingUpEvent()) {
                table.sendEventOptions(channel);
            }
            eventSeat.reconnected(channel);
        } else if (now instanceof Event) {
            limited.sendLimited(channel);
            final OfflineDraft draft = limited.draft();
            if (draft != null && draft.latest() != null) {
                channel.send(draft.latest());
            }
        } else if (now instanceof GauntletPage) {
            gauntlet.send(channel);
        } else if (now instanceof PuzzlePage) {
            puzzle.send(channel);
        } else if (now instanceof ConquestPage) {
            conquest.send(channel);
        } else if (now instanceof RoguePage) {
            rogue.send(channel);
        } else if (now instanceof QuestPage) {
            quest.send(channel);
            // A quest's tournament draft is picked over the Quest page (Forja-Mágica)
            final OfflineDraft questDraft = quest.draft();
            if (questDraft != null && questDraft.latest() != null) {
                channel.send(questDraft.latest());
            }
        } else if (now instanceof Menu) {
            // A guest without a room that arrives while a game is open takes a seat without being asked, once it has a name
            joinHostGame();
        }
    }

    synchronized void disconnected(final BrowserChannel channel) {
        if (browser != channel) {
            return;
        }
        browser = null;
        leftAt = System.currentTimeMillis();
        decks.attach(null);
        if (stage instanceof Playing p) {
            p.gui().detach(channel);
        }
    }

    private static <T extends Record> Handler<WebSession, T> host(final Handler<WebSession, T> handler) {
        return (s, ch, c) -> {
            if (s.isHost()) {
                handler.run(s, ch, c);
            }
        };
    }

    /** A command for whoever holds the host's seat. A player in a room of their own is not told the server's addresses and cannot cheat (Forja-Mágica). */
    private static <T extends Record> Handler<WebSession, T> main(final Handler<WebSession, T> handler) {
        return host((s, ch, c) -> {
            if (s.main) {
                handler.run(s, ch, c);
            }
        });
    }

    void onMessage(final BrowserChannel channel, final JsonObject msg) {
        inRoom(() -> handle(channel, msg));
    }

    private void handle(final BrowserChannel channel, final JsonObject msg) {
        final Record command = MessageJson.decode(msg);
        if (command == null) {
            netLog.warn("Unknown browser message {}", LogSafe.forLog(msg.toString(), 200));
        } else if (gauntletRound(command) || WebGauntlet.COMMANDS.run(gauntlet, channel, command)
                || WebPuzzle.COMMANDS.run(puzzle, channel, command) || WebQuest.COMMANDS.run(quest, channel, command) || WebConquest.COMMANDS.run(conquest, channel, command) || WebRogue.COMMANDS.run(rogue, channel, command) || WebAccounts.COMMANDS.run(accounts, channel, command) || WebCollection.COMMANDS.run(collection, channel, command)
                || COMMANDS.run(this, channel, command) || TableCommands.COMMANDS.run(table, channel, command)
                || OfflineLimited.COMMANDS.run(limited, channel, command)) {
            return;
        } else if (DeckWorkspace.COMMANDS.handles(command)) {
            deckCommand(channel, command);
        } else if (WebGuiGame.COMMANDS.handles(command)) {
            if (stage instanceof Playing p) {
                // HostedMatch ignores the next-game choice of a seat the AI took, so the spectator starts the next game itself
                if (p.spectating() && command instanceof NextGame n && n.decision() == NextGameDecision.CONTINUE) {
                    local.continueMatch();
                } else {
                    p.gui().onCommand(channel, command);
                }
            }
        }
    }

    /** The result screen's gauntlet buttons, while a constructed gauntlet (not a Limited one) is being played. */
    private boolean gauntletRound(final Record command) {
        if (!gauntlet.running() || !(command instanceof Bare b)) {
            return false;
        }
        if (b.t() == Plain.gauntletNext) {
            gauntlet.next();
            return true;
        }
        // A constructed gauntlet has no restarts, as on desktop: its round is already recorded when the result shows
        return b.t() == Plain.gauntletRestart;
    }

    /** A deck editor or importer command. A match fills the whole page, so deck commands are ignored during one. */
    private void deckCommand(final BrowserChannel channel, final Record command) {
        if (stage instanceof Playing) {
            return;
        }
        final boolean closing = command instanceof Bare b && b.t() == Plain.editorClose && stage instanceof Event;
        // The deck thread keeps editor saves and imports off the socket threads, in order with deck searches
        decks.inTurn(() -> {
            // Send the pools first, because closing the editor lists every deck again before the page changes
            if (closing) {
                channel.send(OfflinePools.pools());
            }
            DeckWorkspace.COMMANDS.run(decks, channel, command);
        });
    }

    private void claimHost(final BrowserChannel channel, final String password) {
        if (!mayClaimHost()) {
            netLog.info("{} may not take the host's seat.", label());
        } else if (needsHostPassword() && sessions.logins().waitMillis(HOST_PASSWORD) > 0) {
            channel.send(error(Localizer.getInstance().getMessage("lblWebLoginWait", (sessions.logins().waitMillis(HOST_PASSWORD) + 999) / 1000)));
        } else if (needsHostPassword() && !ServerControl.hostPasswordMatches(password)) {
            // Counted for everyone together, because one guesser can open many browsers (Forja-Mágica)
            sessions.logins().failed(HOST_PASSWORD);
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionWrongHostPassword")));
        } else if (!sessions.claimHost(this)) {
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionAlreadyHosting")));
        }
        channel.send(hello());
    }

    private void leaveLobby() {
        final Stage now = stage;
        final boolean hosting = isHost();
        // Whoever leaves by choice does not go back by themselves
        following = null;
        if (now instanceof Setup && move(now, new Menu())) {
            local.endMatch();
            if (hosting) {
                sessions.tableClosed(this);
            }
            sessions.announcePresence();
        }
    }

    private void openLimited(final BrowserChannel channel, final LimitedOpen open) {
        final EventFormat kind = open.kind() == EventFormat.BOOSTER_DRAFT ? EventFormat.BOOSTER_DRAFT : EventFormat.SEALED;
        final Stage now = stage;
        if (isHost() && ((now instanceof Event e && e.kind() == kind && !open.resume())
                || ((now instanceof Menu || now instanceof Event)
                    && move(now, new Event(kind, open.resume() ? OfflinePools.latest(kind) : null))))) {
            limited.sendLimited(channel);
        }
    }

    /** Moves between the Limited pages, while the browser is on one. */
    private void atPool(final Function<Event, Stage> next) {
        final Stage now = stage;
        if (now instanceof Event e) {
            move(now, next.apply(e));
        }
    }

    /** Opens match setup: a game of this machine's own, set up for an event when limited is not null, or a seat in the host's game. Tells the browser the result. */
    private void openLobby(final BrowserChannel channel, final boolean invite, final EventFormat limited) {
        if (!isHost()) {
            joinHostGame();
            return;
        }
        final Stage from = stage;
        final Opening opening = new Opening();
        // Leaving the old stage closes its match or table before the new one is built
        if (from instanceof Opening || !move(from, opening)) {
            return;
        }
        // A new table replaces the old one, so anyone seated at the old table is told it has closed before it is removed
        if (from instanceof Setup || from instanceof Playing) {
            sessions.tableClosed(this);
        }
        final WebGuiGame gui = new WebGuiGame(settings);
        lobby.forget();
        lobby.setShareable(invite);
        eventSeat.newTable(gui);
        try {
            local.openHost(playerName(), gui, this::lobbyChanged, this::chatted);
            if (invite) {
                // Someone must be able to sit down, so the second seat is left open instead of filled
                lobby.openSeat(1);
            }
            if (limited == null) {
                lobby.restoreSetup(invite);
            }
        } catch (final RuntimeException e) {
            netLog.error(e, "Could not open the lobby");
            gui.close();
            move(opening, new Menu());
            // The move's hello clears the browser's last error, so the reason must be sent after it
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionLobbyFailed", String.valueOf(e.getMessage()))));
            return;
        }
        if (!move(opening, new Setup(gui, invite))) {
            gui.close();
            return;
        }
        applyChosenAvatar();
        if (limited != null) {
            table.setLimited(channel, limited);
        }
        lobby.queueDecks(channel, decks::inTurn);
        lobby.sendState(channel);
        sessions.tableOpened(this);
        sessions.seatsMayHaveChanged(this);
    }

    /** Makes a room for this browser, which then has the whole start page (Forja-Mágica). Without one it can only wait for the host's table. */
    private void ownRoom(final BrowserChannel channel) {
        if (main || own != null || !(stage instanceof Menu)) {
            return;
        }
        final String problem = playerName() == null ? Localizer.getInstance().getMessage("lblWebSessionNameEmpty") : sessions.giveRoom(this);
        channel.send(hello());
        if (problem != null) {
            // The hello clears the browser's last error
            channel.send(error(problem));
        }
        sessions.announcePresence();
    }

    /** Sits down at the open table of the player with this name, if it still takes one more. */
    private void joinTable(final BrowserChannel channel, final String name) {
        final WebSession table = sessions.ownerOf(name);
        if (table == null || table == this || !table.takesOneMore()) {
            channel.send(error(Localizer.getInstance().getMessage("lblWebTableNotOpen")));
            return;
        }
        join(table);
    }

    private boolean takesOneMore() {
        final OpenTable table = openTable();
        return table != null && !table.playing() && table.free() > 0;
    }

    /** Takes a seat in the host's game, for a browser with no room to do anything else in. */
    void joinHostGame() {
        final WebSession host = sessions.host();
        if (!main && own == null && host != null) {
            join(host);
        }
    }

    /** Takes a seat at another player's table. Runs off the host UI thread, because taking a seat waits for the server. */
    void join(final WebSession table) {
        inRoom(() -> joinInRoom(table));
    }

    private void joinInRoom(final WebSession table) {
        final String seatName = name;
        final Opening joining = new Opening();
        // Only one seat is taken at a time. The stage shows that a join is in progress until it succeeds or fails
        synchronized (this) {
            if (table == this || at != null || !(stage instanceof Menu) || !table.takesOneMore() || browser == null || seatName == null) {
                return;
            }
            // Set before the move, whose hello already shows the browser as a guest
            at = table;
            following = table;
            move(stage, joining);
        }
        ui.runBackgroundTask("Joining", () -> {
            ui.invokeInEdtAndWait(lobby::forget);
            final WebGuiGame gui = new WebGuiGame(settings);
            gui.whenOpened(() -> guestMatchOpened(gui));
            eventSeat.newTable(gui);
            try {
                local.openGuest(table.local.server(), seatName, gui, this::lobbyChanged, this::chatted, () -> gameGone(true));
            } catch (final RuntimeException e) {
                netLog.error(e, "Could not take a seat");
                gui.close();
                move(joining, new Menu());
                // The waiting card already says "Could not take a seat", so only the reason is sent
                tell(error(e.getMessage()));
                return;
            }
            if (!move(joining, new Setup(gui, true))) {
                // The game closed while the seat was being taken
                gui.close();
                local.endMatch();
                return;
            }
            ui.invokeInEdtLater(() -> {
                applyChosenAvatar();
                final BrowserChannel b = browser;
                if (b != null) {
                    lobby.queueDecks(b, decks::inTurn);
                    lobby.sendState(b);
                }
            });
        });
    }

    /** Pays this session's account the packs of the table's match once it is over (Forja-Mágica). A session with no account gets none. */
    private void payPacks(final WebGuiGame gui) {
        final forge.web.accounts.Accounts.Account a = account();
        if (a == null) {
            return;
        }
        final forge.web.accounts.Collection mine = forge.web.accounts.Collection.of(sessions.logins().accounts(), a);
        payPacks(gui, mine, Rewards.ownedOnly(lobby.deckOf(local.webSeat()), mine));
    }

    private void payPacks(final WebGuiGame gui, final forge.web.accounts.Collection mine, final boolean owned) {
        final Rewards.MatchWatch watch = new Rewards.MatchWatch(owned);
        gui.onGameOver(() -> {
            final Rewards.Prize prize = watch.gameOver(gui.getGameView(), gui.getLocalPlayers(), mine);
            final BrowserChannel b = browser;
            if (prize != null && b != null) {
                b.send(WebCollection.reward(prize));
            }
        });
    }

    /** Pays the packs of a game mode's match (Forja-Mágica). The modes that deal or limit the deck count as the player's own cards. A gauntlet's deck is any deck, so it must be made of the cards the account owns, as at a table. */
    private void payModePacks(final Playing playing) {
        final forge.web.accounts.Accounts.Account a = account();
        if (a == null) {
            return;
        }
        final forge.web.accounts.Collection mine = forge.web.accounts.Collection.of(sessions.logins().accounts(), a);
        final forge.gamemodes.gauntlet.GauntletData gauntletPlayed = playing.back() instanceof GauntletPage ? FModel.getGauntletData() : null;
        payPacks(playing.gui(), mine, !(playing.back() instanceof GauntletPage)
                || gauntletPlayed != null && Rewards.ownedOnly(gauntletPlayed.getUserDeck(), mine));
    }

    /** The host started the match, so this guest's browser follows its seat into the game. */
    private void guestMatchOpened(final WebGuiGame gui) {
        final Stage now = stage;
        if (now instanceof Setup s && s.gui() == gui && move(now, new Playing(gui, true, false, null))) {
            attach(gui);
            payPacks(gui);
        }
    }

    /** The table closed for this guest. Its seat is removed and its browser goes back to the start page. With back it also sits down at the owner's next table. */
    void gameGone(final boolean back) {
        inRoom(() -> {
            final Stage now = stage;
            if (at == null) {
                return;
            }
            if (!back) {
                following = null;
            }
            if (!(now instanceof Menu) && move(now, new Menu())) {
                local.endMatch();
            }
        });
    }

    /** The table changed. The browser is shown it only once it is set up. Until then it is still being built. */
    void lobbyChanged() {
        inRoom(() -> ui.invokeInEdtLater(() -> {
            if (isHost()) {
                sessions.seatsMayHaveChanged(this);
            }
            final BrowserChannel b = browser;
            if (b != null && stage instanceof Setup) {
                // A guest learns the host's format or card pool only here, so its deck list is rebuilt here too
                lobby.relistDecks(b, decks::inTurn);
                lobby.sendState(b);
            }
        }));
    }

    private void chatted(final String from, final String text) {
        if (from == null) {
            tell(new ChatLine(null, text, false));
        } else if (isHost()) {
            // Lines typed in a browser here already went out through WebHub.say, so relay passes on only desktop and mobile players' lines
            sessions.relay(from, text);
        }
    }

    /** Takes the name this browser asked for, unless the name has a problem. A guest waiting for a name then takes its seat. */
    private void rename(final BrowserChannel channel, final String wanted, final Integer face, final Integer back) {
        final String problem = nameProblem(wanted);
        if (problem != null) {
            channel.send(error(problem));
            return;
        }
        netLog.info("{} takes the name {}.", label(), LogSafe.forLog(wanted.trim()));
        name = wanted.trim();
        if (face != null) {
            avatar = face;
        }
        if (back != null) {
            sleeve = back;
        }
        ui.invokeInEdtLater(this::applyChosenAvatar);
        channel.send(hello());
        sessions.announcePresence();
        joinHostGame();
    }

    /** Puts the avatar chosen on the start page on this session's seat, once it has a seat. A guest's remembered sleeve goes on it too. */
    private void applyChosenAvatar() {
        final Integer face = avatar;
        final Integer back = sleeve;
        final int seat = local.webSeat();
        if (seat < 0 || !(stage instanceof Setup)) {
            return;
        }
        if (face != null) {
            lobby.setAvatar(seat, face);
        }
        // A guest's seat starts with the host's sleeve, because the netplay login reads the host's preferences
        if (back != null && !isHost()) {
            lobby.setSleeve(seat, back);
        }
    }

    /** Why a name cannot be this player's, or null if it can. */
    private String nameProblem(final String wanted) {
        final String trimmed = wanted == null ? "" : wanted.trim();
        if (trimmed.isEmpty()) {
            return Localizer.getInstance().getMessage("lblWebSessionNameEmpty");
        }
        // A logged-in player plays under the account's name, and nobody else may take an account's name (Forja-Mágica)
        final Logins.Who login = who;
        if (login != null && !trimmed.equalsIgnoreCase(login.account().name())) {
            return Localizer.getInstance().getMessage("lblWebAccountNameFixed", login.account().name());
        }
        if (login == null && sessions.logins().accounts().byName(trimmed) != null) {
            return Localizer.getInstance().getMessage("lblWebAccountNameReserved", trimmed);
        }
        if (trimmed.length() > MAX_NAME_LENGTH) {
            return Localizer.getInstance().getMessage("lblWebDeckStoreNameTooLong", MAX_NAME_LENGTH);
        }
        if (sessions.nameTaken(trimmed, this)) {
            return Localizer.getInstance().getMessage("lblWebSessionNameTaken", trimmed);
        }
        return null;
    }

    void applySeat(final BrowserChannel channel, final SetSeat seat) {
        // The name on the player's own seat is the name they play under, so it follows the same rules as the first name they chose
        if (seat.name() != null && seat.index() == local.webSeat()) {
            final String problem = nameProblem(seat.name());
            if (problem != null) {
                // Match setup has no line for errors, and the seat keeps its old name, so a notice is enough
                channel.send(new Notice(Localizer.getInstance().getMessage("lblWebSessionNameNotChanged"), problem, false));
            } else {
                name = seat.name().trim();
                lobby.setName(seat.index(), name);
            }
        } else if (seat.name() != null) {
            lobby.setName(seat.index(), seat.name());
        }
        if (seat.deck() != null) {
            lobby.setDeck(seat.index(), seat.deck());
        }
        if (seat.avatar() != null && lobby.setAvatar(seat.index(), seat.avatar()) && seat.index() == local.webSeat()) {
            // The avatar on the player's own seat is the one shown for them everywhere else too
            avatar = seat.avatar();
            sessions.announcePresence();
        }
        if (seat.sleeve() != null) {
            lobby.setSleeve(seat.index(), seat.sleeve());
            if (seat.index() == local.webSeat()) {
                sleeve = seat.sleeve();
            }
        }
        if (seat.commander() != null) {
            lobby.setCommander(seat.index(), seat.commander());
        }
        if (seat.aiProfile() != null) {
            lobby.setAiProfile(seat.index(), seat.aiProfile());
        }
    }

    public Hello hello() {
        final Hello[] made = new Hello[1];
        inRoom(() -> made[0] = helloInRoom());
        return made[0];
    }

    private Hello helloInRoom() {
        final Stage now = stage;
        final boolean isHost = isHost();
        return new Hello(screen(now), now instanceof Playing p && p.spectating(), isHost,
                // Nobody becomes host by arriving, so a browser is offered the host's seat whenever it is free
                !main && own == null && sessions.hostSeatFree() && mayClaimHost(), needsHostPassword(),
                // A game with no invited players has nobody to talk to, so the browser hides the chat completely
                invited(now) || !isHost || own != null,
                playerName(),
                // Seat 0 is the player and seat 1 the opponent, as in the desktop lobby's saved choices
                seatIndices(FPref.UI_AVATARS), seatIndices(FPref.UI_SLEEVES),
                SkinSprites.avatarCount(), SkinSprites.sleeveCount(), DeckCatalog.savedSleeveArt(),
                now instanceof Event e ? e.pool() : null, isHost ? FModel.getDecks().getSealed().size() : 0,
                now instanceof Event e ? e.kind() : null,
                limited.draft() != null || (now instanceof QuestPage && quest.draft() != null) || (now instanceof Setup && eventSeat.drafting()),
                isHost ? OfflinePools.storage(EventFormat.BOOSTER_DRAFT).size() : 0,
                // The jar's manifest holds the version, so a server run from classes has none
                WebSession.class.getPackage().getImplementationVersion(),
                // The menu's volume slider and music need the settings before any match sends them with its controls
                Options.values(settings), number,
                // Leaving a quest match that is not over costs the match, so the browser asks first (Forja-Mágica)
                now instanceof Playing p0 && p0.back() instanceof RoguePage ? QuestMatch.battle
                        : now instanceof Playing p && p.back() instanceof QuestPage ? quest.matchKind()
                        : now instanceof Playing p2 && p2.back() instanceof ConquestPage ? QuestMatch.battle : null,
                // The account's name as it is now, and whether this browser may manage the accounts (Forja-Mágica)
                account() == null ? null : account().name(), accounts.manages(), main, keepsDecks());
    }

    private static Screen screen(final Stage stage) {
        if (stage instanceof Opening) {
            return Screen.opening;
        }
        if (stage instanceof Setup) {
            return Screen.setup;
        }
        if (stage instanceof Event) {
            return Screen.event;
        }
        if (stage instanceof GauntletPage) {
            return Screen.gauntlet;
        }
        if (stage instanceof PuzzlePage) {
            return Screen.puzzle;
        }
        if (stage instanceof QuestPage) {
            return Screen.quest;
        }
        if (stage instanceof ConquestPage) {
            return Screen.conquest;
        }
        if (stage instanceof RoguePage) {
            return Screen.rogue;
        }
        return stage instanceof Playing ? Screen.playing : Screen.menu;
    }

    /** The draft this browser picks in: its own draft against the computer, or its seat's draft while the table drafts. */
    private Draft draft() {
        final OfflineDraft offline = limited.draft();
        if (offline == null && stage instanceof QuestPage && quest.draft() != null) {
            return quest.draft();
        }
        return offline != null ? offline : stage instanceof Setup ? eventSeat.draft() : null;
    }

    static boolean invited(final Stage stage) {
        if (stage instanceof Setup s) {
            return s.invited();
        }
        return stage instanceof Playing p && p.invited();
    }

    private static List<Integer> seatIndices(final FPref pref) {
        return List.of(NetplaySeat.storedIndex(pref, 0), NetplaySeat.storedIndex(pref, 1));
    }

    public static ErrorMessage error(final String message) {
        return new ErrorMessage(message);
    }

    private void start(final BrowserChannel channel, final Start msg) {
        if (!isHost()) {
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionHostStarts")));
            return;
        }
        final Stage from = stage;
        if (!(from instanceof Setup setup)) {
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionNoLobby")));
            return;
        }
        final List<String> problems = lobby.problems();
        if (!problems.isEmpty()) {
            channel.send(error(problems.get(0)));
            return;
        }
        // Saves the seats' looks and the host's name, so HostedMatch does not ask for a name
        lobby.saveLooks();
        // Prepared before leaving the lobby, so the page stays where it was if the host backs out of the illegal-deck question
        final Runnable begin;
        try {
            begin = local.prepare();
        } catch (final RuntimeException e) {
            netLog.error(e, "Could not start the match");
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionMatchFailed", String.valueOf(e.getMessage()))));
            return;
        }
        if (begin == null) {
            return;
        }
        final Playing playing = new Playing(setup.gui(), setup.invited(), msg.spectate(), null);
        if (!move(from, playing)) {
            return;
        }
        attach(playing.gui());
        if (!playing.spectating()) {
            payPacks(playing.gui());
        }
        try {
            begin.run();
            if (playing.spectating()) {
                local.spectate();
            }
        } catch (final RuntimeException e) {
            netLog.error(e, "Could not start the match");
            local.endMatch();
            move(playing, new Menu());
            // The table closed with the match, and nothing else tells the guests seated at it
            sessions.tableClosed(this);
            channel.send(error(Localizer.getInstance().getMessage("lblWebSessionMatchFailed", String.valueOf(e.getMessage()))));
        }
    }

    /** Leaves the match: to the pool it came from, to a new table of the same kind for the host, or to the menu for a guest. */
    private void leave() {
        final Stage from = stage;
        if (!(from instanceof Playing playing)) {
            return;
        }
        final BrowserChannel b = browser;
        if (playing.back() instanceof GauntletPage) {
            gauntlet.stop();
            local.endMatch();
            if (move(from, playing.back()) && b != null) {
                gauntlet.send(b);
            }
            return;
        }
        if (playing.back() instanceof RoguePage) {
            rogue.leaving();
            local.endMatch();
            rogue.leftMatch(move(from, playing.back()));
            return;
        }
        if (playing.back() instanceof PuzzlePage) {
            local.endMatch();
            if (move(from, playing.back()) && b != null) {
                puzzle.send(b);
            }
            return;
        }
        if (playing.back() instanceof ConquestPage) {
            conquest.leaving();
            local.endMatch();
            // Settling the battle and sending the page are one step, so the page shows the battle's result
            conquest.leftMatch(move(from, playing.back()) ? b : null);
            return;
        }
        if (playing.back() instanceof QuestPage) {
            quest.leaving();
            local.endMatch();
            // Settling the duel and sending the page are one step, so the page shows the duel's result
            quest.leftMatch(move(from, playing.back()) ? b : null);
            return;
        }
        if (playing.back() != null) {
            limited.stopGauntlet();
            local.endMatch();
            if (move(from, playing.back()) && b != null) {
                limited.sendLimited(b);
            }
            return;
        }
        if (isHost() && b != null) {
            // An event's matches follow one another, so the new table plays the same event's decks
            final ServerGameLobby was = local.hostedLobby();
            final GameLobbyData data = was == null ? null : was.getData();
            final String event = data != null && data.isLimitedMode() ? data.getActiveEventId() : null;
            final GameType type = data == null ? null : data.getLimitedType();
            final boolean decksOnly = data != null && data.isActiveConformance();
            // The new table gets the old table's settings, so a rematch needs no new choices
            final Lobby.Kept kept = event == null ? lobby.keep() : null;
            // Opening the lobby leaves the match and closes it
            openLobby(b, playing.invited(), null);
            if (event != null) {
                lobby.events().playEvent(event, type, decksOnly);
                lobby.relistDecks(b, decks::inTurn);
            } else if (kept != null) {
                lobby.restore(kept);
                lobby.relistDecks(b, decks::inTurn);
                lobby.sendState(b);
            }
        } else {
            final WebSession table = at;
            final boolean over = playing.gui().getGameView() != null && playing.gui().getGameView().isGameOver();
            if (move(from, new Menu())) {
                local.endMatch();
                // Whoever leaves a match that is over waits for the owner's rematch. Whoever walks out of one has had enough of that table
                following = over ? table : null;
                if (table != null && over) {
                    join(table);
                }
                joinHostGame();
            }
        }
    }

    /** Releases this browser's match and seat without stopping the process. */
    void shutdown() {
        inRoom(() -> {
            closeGui();
            at = null;
            following = null;
            sessions.tableClosed(this);
            local.shutdown();
        });
        final Room room = own;
        if (room != null) {
            room.close();
        }
    }

    /** How long the browser has been gone, or 0 while one is attached. */
    long millisGone() {
        return attached() || leftAt == 0 ? 0 : System.currentTimeMillis() - leftAt;
    }

    /** Each GUI holds its own thread, so a closing session must close its GUI. */
    private synchronized void closeGui() {
        final WebGuiGame gui = guiOf(stage);
        stage = new Menu();
        if (gui != null) {
            gui.close();
        }
    }
}
