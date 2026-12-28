package forge.web;

import forge.model.PlayerData;
import forge.web.accounts.AccountDecks;
import forge.web.accounts.Accounts.Account;
import forge.web.accounts.Logins;
import com.google.gson.JsonObject;
import forge.gamemodes.match.LobbySlot;
import forge.gamemodes.match.LobbySlotType;
import forge.gamemodes.net.event.MessageEvent;
import forge.gamemodes.net.server.FServerManager;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.util.ThreadUtil;
import forge.web.lobby.Lobby;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.ToBrowser.Address;
import forge.web.protocol.ToBrowser.ChatLine;
import forge.web.protocol.ToBrowser.OpenTable;
import forge.web.protocol.ToBrowser.OpenTables;
import forge.web.protocol.ToBrowser.Person;
import forge.web.protocol.ToBrowser.Presence;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Consumer;

/** Every browser attached to this process, each with its own session. Only the web port must be reachable from outside. */
final class WebHub implements WebServer.Endpoint, IHasForgeLog {
    /** The most browsers tracked at once, because anyone with an invite link can open one browser after another. */
    static final int MOST_SESSIONS = 64;
    /** How long the host's seat stays reserved for a browser that has left, so a reload keeps the seat. */
    private static final int HOST_GRACE_MILLIS = 20_000;
    /** How long a drafting seat's browser may be gone before the draft host is told the player left. */
    private static final int DRAFT_HOLD_MILLIS = 15_000;
    /** How long a room's game waits for its player, who may have closed the browser for good. */
    private static final int ROOM_GRACE_MILLIS = 30 * 60_000;
    /** The most rooms at once. Each may run a match of its own on this machine. */
    static final int MOST_ROOMS = Integer.getInteger("forge.web.mostRooms", 12);
    /** Enough of the conversation for a browser that arrives late to see what was said. */
    private static final int CHAT_KEPT = 60;
    private final WebGuiBase ui;
    private final long idleMillis;
    private final Runnable onQuit;
    /** Sessions by the id that their browser stores. A reload then returns to the seat it left instead of taking a new one. */
    private final Map<String, WebSession> byId = new ConcurrentHashMap<>();
    private final Map<BrowserChannel, WebSession> byChannel = new ConcurrentHashMap<>();
    private volatile WebSession host;
    private volatile WebServer server;
    /** Set from the console's checkbox or the keepOpen launch flag. Without a console, nothing else shows that Forge is running. */
    private boolean quitWhenEmpty = true;
    private volatile boolean stopping;
    /** The app players in the last list of who is here. It is used to detect when one arrives or leaves. */
    private volatile List<String> appSeatNames = List.of();
    /** Runs when no browser has been connected for a while. That is the only sign that the players have finished. */
    private ScheduledFuture<?> idle;
    /** Whether the router has agreed to forward the port. This decides how the internet link is described. */
    private volatile boolean portForwarded;
    private final Deque<ChatLine> said = new ArrayDeque<>();
    /** Each account's data, by account id. Two rooms of one account must never hold two copies of its saves. */
    private final Map<String, PlayerData> dataOf = new ConcurrentHashMap<>();
    private final Object tablesLock = new Object();
    /** The open tables as the browsers were last told. */
    private OpenTables toldTables = new OpenTables(List.of());

    WebHub(final WebGuiBase ui, final long idleMillis, final Runnable onQuit) {
        this.ui = ui;
        this.idleMillis = idleMillis;
        this.onQuit = onQuit;
        // This also covers a browser that never opens
        idle = ThreadUtil.delay((int) idleMillis, onQuit);
    }

    void portForwarded(final boolean value) {
        portForwarded = value;
    }

    /** The server is built around this endpoint, so it can only be passed in after the server exists. */
    void setServer(final WebServer server) {
        this.server = server;
    }

    @Override
    public void connected(final BrowserChannel channel, final String clientId, final boolean local) {
        connected(channel, clientId, local, null);
    }

    @Override
    public void connected(final BrowserChannel channel, final String clientId, final boolean local, final Logins.Who who) {
        final WebSession session = sessionFor(channel, clientId, local, who);
        if (session == null) {
            netLog.warn("Turned a browser away: {} are already here.", MOST_SESSIONS);
            channel.close();
            return;
        }
        // A tab replaced by this one is ignored until its socket closes
        byChannel.values().removeIf(s -> s == session);
        byChannel.put(channel, session);
        holdOpen();
        seatLoggedIn(session, local);
        final long away = session.secondsAway();
        if (away < 0) {
            netLog.info("{} arrived from {}.", session.label(), local ? "this machine" : "another machine");
        } else {
            netLog.info("{} came back after {} s.", session.label(), away);
        }
        session.connected(channel);
        // Greet after the session releases its own lock, because shutdown takes this lock and then each session's lock
        greet(session);
        // If this browser holds a seat, the others were told that it had left
        announcePresence();
    }

    /** The accounts' logins (Forja-Mágica). A test sets its own, so it never touches the user folder's accounts. */
    private volatile Logins logins;

    Logins logins() {
        final Logins l = logins;
        return l != null ? l : Logins.shared();
    }

    void useLogins(final Logins l) {
        logins = l;
    }

    /** Stops the process from quitting before anyone connects. Used when the console shows that Forge is running. */
    synchronized void visibleElsewhere() {
        holdOpen();
    }

    /** Whether the host's seat is free. The browser offers the seat when this is true. */
    boolean hostSeatFree() {
        return host == null;
    }

    /** Takes the host's seat for this session if it is still free. If two claims arrive at once, only one wins. */
    synchronized boolean claimHost(final WebSession session) {
        if (host != null) {
            return host == session;
        }
        if (session.hasRoom()) {
            if (session.hasGame()) {
                return false;
            }
            session.closeRoom();
        }
        host = session;
        session.becomeHost();
        netLog.info("A browser has taken the host's seat.");
        announceSeat();
        announcePresence();
        return true;
    }

    /**
     * A player who logs in gets the start page with every way to play, instead of waiting for a table (Forja-Mágica). The owner, who is
     * on the machine running Forge or has an admin account, gets the host's seat, and a friend gets a room of their own.
     */
    private synchronized void seatLoggedIn(final WebSession session, final boolean local) {
        if (session.account() == null || host == session || session.hasRoom()) {
            return;
        }
        if (local || session.account().admin()) {
            takeHostSeat(session, local);
        }
        if (host != session) {
            giveRoom(session);
        }
    }

    /**
     * Gives a session a room if it can have one now, and otherwise returns why not. A player with an account plays with that account's data,
     * and one without an account gets a room that is thrown away when they leave (Forja-Mágica).
     */
    synchronized String giveRoom(final WebSession session) {
        if (stopping || host == session || session.hasRoom()) {
            return null;
        }
        final Account account = session.account();
        if (account != null) {
            final WebSession other = byId.values().stream().filter(s -> s != session && s.hasRoom() && s.account() != null
                    && s.account().id().equals(account.id())).findFirst().orElse(null);
            if (other != null) {
                // The account's saves are open in one place at a time. The browser the player came to last gets them, unless a game runs in the other
                if (other.attached() && other.hasGame()) {
                    return Localizer.getInstance().getMessage("lblWebRoomElsewhere");
                }
                other.closeRoom();
                other.tellHello();
            }
        }
        if (rooms() >= MOST_ROOMS) {
            byId.values().stream().filter(s -> s.hasRoom() && !s.attached() && !s.hasGame()).forEach(WebSession::closeRoom);
        }
        if (rooms() >= MOST_ROOMS) {
            return Localizer.getInstance().getMessage("lblWebRoomsFull");
        }
        final Room room;
        try {
            room = account != null ? Room.of(dataOf.computeIfAbsent(account.id(), id -> new PlayerData(
                    logins().accounts().dataDir(account).toFile(), AccountDecks.decks(logins().accounts(), account))))
                    : Room.temporary(Files.createTempDirectory("forge-guest").toFile());
        } catch (final IOException e) {
            netLog.error(e, "Could not make a guest's room");
            return Localizer.getInstance().getMessage("lblWebRoomFailed");
        }
        session.takeRoom(room);
        netLog.info("{} has a room of their own.", session.label());
        return null;
    }

    private long rooms() {
        return byId.values().stream().filter(WebSession::hasRoom).count();
    }

    /** Stops what an empty room keeps running, and closes a room whose player has been gone for long, game and all. */
    private void restRoom(final WebSession session) {
        if (stopping || !session.hasRoom() || session.attached()) {
            return;
        }
        if (!session.hasGame()) {
            if (session.millisGone() >= ROOM_GRACE_MILLIS) {
                session.closeRoom();
            } else {
                session.restRoom();
            }
        } else if (session.millisGone() >= ROOM_GRACE_MILLIS && byId.values().stream().noneMatch(s -> s.at() == session && s.attached())) {
            netLog.info("{} has not come back. Their game is closed.", session.label());
            synchronized (this) {
                byId.values().remove(session);
            }
            session.closeRoom();
        }
    }

    /**
     * Takes the host's seat for the owner when it is free. On the machine running Forge it is also taken from a browser there that holds it
     * without an account and is not playing, such as the window Forge opened at launch. The owner's other browser gives it up too, unless it is
     * in a game.
     */
    private void takeHostSeat(final WebSession session, final boolean local) {
        final WebSession holder = host;
        if (holder != null) {
            final boolean own = holder.account() != null && holder.account().id().equals(session.account().id());
            if (holder.hasGame() || !own && (!local || !holder.onThisMachine() || holder.account() != null)) {
                return;
            }
            netLog.info("{} logged in and takes the host's seat from {}.", session.label(), holder.label());
            holder.loseHost();
            host = null;
            final BrowserChannel b = holder.browser();
            if (b != null) {
                b.send(holder.hello());
            }
        }
        claimHost(session);
    }

    /** Frees the host's seat once its browser has been gone for a while, unless the session holds a game. */
    private synchronized void releaseHostIfAbandoned() {
        if (host == null || host.attached() || host.hasGame()) {
            return;
        }
        netLog.info("The host's browser has not come back. The seat is free again.");
        host.loseHost();
        host = null;
        announceSeat();
    }

    /** The process stays alive while any browser is attached, so the host closing their browser does not end a guest's game. */
    private synchronized void holdOpen() {
        if (idle != null) {
            idle.cancel(false);
            idle = null;
        }
    }

    /** Sets whether the process ends once the last browser has left. Turning it on takes effect the next time a browser leaves. */
    synchronized void quitWhenEmpty(final boolean value) {
        quitWhenEmpty = value;
        if (!value && idle != null) {
            idle.cancel(false);
            idle = null;
        }
    }

    private synchronized void letGo() {
        if (quitWhenEmpty && idle == null && byChannel.isEmpty()) {
            netLog.info("No browser is attached. Forge will close in {} seconds.", idleMillis / 1000);
            idle = ThreadUtil.delay((int) idleMillis, this::quitUnlessAppsSeated);
        }
    }

    /** A desktop or mobile player at the host's table has no browser, so the wait starts again while one is seated. */
    private void quitUnlessAppsSeated() {
        synchronized (this) {
            idle = null;
            if (stopping || !quitWhenEmpty || !byChannel.isEmpty()) {
                return;
            }
            if (!appSeats().isEmpty()) {
                letGo();
                return;
            }
        }
        onQuit.run();
    }

    /** The session a browser returns to, or a new one, or null when full. The key includes where the browser is, so another machine never reaches this machine's session. */
    private synchronized WebSession sessionFor(final BrowserChannel channel, final String clientId, final boolean local, final Logins.Who who) {
        final String id = clientId.isEmpty() ? String.valueOf(System.identityHashCode(channel)) : clientId;
        // A browser that logs in to another account gets another session, so it never continues as the account before (Forja-Mágica)
        final String key = (local ? "local:" : "remote:") + (who == null ? "" : "account:" + who.account().id() + ":") + id;
        final WebSession known = byId.get(key);
        if (known == null && who != null) {
            // A player who comes back in another browser goes on with the game they left (Forja-Mágica)
            final String account = key.substring(0, key.length() - id.length());
            for (final Map.Entry<String, WebSession> e : byId.entrySet()) {
                final WebSession left = e.getValue();
                if (e.getKey().startsWith(account) && !left.attached() && left.hasGame()) {
                    byId.remove(e.getKey());
                    byId.put(key, left);
                    left.loggedIn(who);
                    return left;
                }
            }
        }
        if (known != null) {
            known.loggedIn(who);
            return known;
        }
        if (byId.size() >= MOST_SESSIONS) {
            byId.values().removeIf(s -> {
                final boolean idle = !s.attached() && !s.hasGame() && s != host;
                if (idle) {
                    s.closeRoom();
                }
                return idle;
            });
            if (byId.size() >= MOST_SESSIONS) {
                return null;
            }
        }
        // Nobody becomes host by arriving. A browser asks for the seat, and the first to ask while it is free gets it
        final WebSession session = new WebSession(ui, this, local);
        session.loggedIn(who);
        byId.put(key, session);
        return session;
    }

    @Override
    public void disconnected(final BrowserChannel channel) {
        // Stopping the server closes every browser's socket after the sessions have shut down
        if (stopping) {
            return;
        }
        final WebSession session = byChannel.remove(channel);
        if (session != null) {
            netLog.info("{} left.", session.label());
            session.disconnected(channel);
            announcePresence();
            ThreadUtil.delay(DRAFT_HOLD_MILLIS, session.eventSeat()::goneAWhile);
        }
        letGo();
        // A seat held by a browser that never comes back would leave nobody able to set up the table
        ThreadUtil.delay(HOST_GRACE_MILLIS, this::releaseHostIfAbandoned);
        if (session != null && session.hasRoom()) {
            ThreadUtil.delay(HOST_GRACE_MILLIS, () -> restRoom(session));
            ThreadUtil.delay(ROOM_GRACE_MILLIS + 1_000, () -> restRoom(session));
        }
    }

    @Override
    public void onMessage(final BrowserChannel channel, final JsonObject message) {
        final WebSession session = byChannel.get(channel);
        if (session != null) {
            session.onMessage(channel, message);
        }
    }

    /** The guest with this name at the owner's table. A session whose browser left can still hold the seat. */
    private WebSession seatedGuest(final WebSession owner, final String name) {
        for (final WebSession session : byId.values()) {
            if (session.at() == owner && session.seatedAsGuest() && name != null && name.equalsIgnoreCase(session.playerName())) {
                return session;
            }
        }
        return null;
    }

    private static boolean drafting(final WebSession owner) {
        final ServerGameLobby table = owner.local().hostedLobby();
        return table != null && Lobby.drafting(table);
    }

    /**
     * A table's owner gives a disconnected guest's seat to a waiting browser. That browser takes over the session that holds the seat, so it
     * cannot have an account or a room, which belong to another session.
     */
    void giveSeat(final WebSession owner, final String from, final String to) {
        final WebSession seat;
        final WebSession taker;
        final BrowserChannel channel;
        synchronized (this) {
            seat = seatedGuest(owner, from);
            taker = byId.values().stream().filter(s -> s.attached() && s != host && !s.hasRoom() && s.account() == null && !s.hasGame() && to != null && to.equalsIgnoreCase(s.playerName()))
                    .findFirst().orElse(null);
            channel = taker == null ? null : taker.browser();
            if (seat == null || channel == null || seat.attached() || seat.account() != null || seat.hasRoom()) {
                return;
            }
            // Otherwise the browser that left would come back to a seat it no longer has
            byId.values().remove(seat);
            byId.replaceAll((key, session) -> session == taker ? seat : session);
            byChannel.put(channel, seat);
        }
        taker.disconnected(channel);
        taker.shutdown();
        seat.connected(channel);
        greet(seat);
        announcePresence();
    }

    /** A table's owner takes a disconnected guest's seat away, and the guest's name with it. */
    void dropPlayer(final WebSession owner, final String name) {
        final WebSession seat = seatedGuest(owner, name);
        // The draft host handles a drafter who has left. It holds the seat until the player returns
        if (seat == null || seat.attached() || drafting(owner)) {
            return;
        }
        // A match cannot lose a player, so the AI keeps playing. A table's seat opens when the guest's connection closes
        owner.local().handToAi(seat.local().webSeat());
        seat.gameGone(false);
        announcePresence();
    }

    /** Sends the guest in this seat of the owner's table back to the start page, which opens the seat. Returns false when no guest holds it. */
    boolean releaseGuestAt(final WebSession owner, final int index) {
        final ServerGameLobby table = owner.local().hostedLobby();
        if (table == null || drafting(owner) || index < 0 || index >= table.getNumberOfSlots()) {
            return false;
        }
        // Find the guest by name, because a client keeps its original seat number when a seat below it is removed
        final WebSession guest = seatedGuest(owner, table.getSlot(index).getName());
        if (guest != null) {
            guest.gameGone(false);
        }
        return guest != null;
    }

    /** The host's lobby, where the table's event and its draft run, or null when nobody is hosting one. */
    ServerGameLobby hostLobby() {
        final WebSession h = host;
        return h == null ? null : h.local().hostedLobby();
    }

    /** Sends the owner's table to every browser at it again, after a change that no lobby update carries. */
    void lobbyChanged(final WebSession owner) {
        forEachAt(owner, WebSession::lobbyChanged);
    }

    /** Redraws the dial of every seat at the owner's table after a pod player left or came back. */
    void seatsChanged(final WebSession owner) {
        forEachAt(owner, s -> s.eventSeat().seatsChanged());
    }

    /** Everyone at a table, its owner included. */
    private void forEachAt(final WebSession owner, final Consumer<WebSession> action) {
        for (final WebSession session : byId.values()) {
            if (session == owner || session.at() == owner) {
                action.accept(session);
            }
        }
    }

    /** Shuts down every session. Guests go first, so no guest session stays open after its game. */
    synchronized void shutdown() {
        stopping = true;
        holdOpen();
        // A guest leaves its table before the table's owner closes it
        for (final boolean guests : new boolean[] {true, false}) {
            for (final WebSession session : byId.values()) {
                if (session != host && guests == (session.at() != null)) {
                    session.shutdown();
                }
            }
        }
        if (host != null) {
            host.shutdown();
            host = null;
        }
        byId.clear();
        byChannel.clear();
    }

    int playersHere() {
        return (int) byId.values().stream().filter(WebSession::attached).count();
    }

    /** Whoever holds the host's seat, or null. A browser with no room of its own sits down at that table by itself. */
    WebSession host() {
        return host;
    }

    /** The owner of an open table, by name, or null. */
    WebSession ownerOf(final String name) {
        return byId.values().stream().filter(s -> s.openTable() != null && name != null && name.equalsIgnoreCase(s.playerName())).findFirst().orElse(null);
    }

    /** The tables that others may sit down at, or could once their match is over. */
    private OpenTables openTables() {
        return new OpenTables(byId.values().stream().map(WebSession::openTable).filter(Objects::nonNull)
                .sorted(Comparator.comparing(OpenTable::owner, String.CASE_INSENSITIVE_ORDER)).toList());
    }

    /** Tells every browser which tables are open, if that has changed. */
    private void announceTables() {
        final OpenTables now;
        synchronized (tablesLock) {
            now = openTables();
            if (now.equals(toldTables)) {
                return;
            }
            toldTables = now;
        }
        byId.values().forEach(session -> session.tell(now));
    }

    /** Whether another player here or a computer at the host's table has this name, ignoring case. */
    boolean nameTaken(final String name, final WebSession asking) {
        for (final WebSession session : byId.values()) {
            if (session != asking && (session.attached() || session.hasGame() || session == host)
                    && name.equalsIgnoreCase(session.playerName())) {
                return true;
            }
        }
        final WebSession h = host;
        return h != null && (h.lobby().seatsOf(LobbySlotType.AI).stream().anyMatch(s -> name.equalsIgnoreCase(s.getName()))
                || appSeats().stream().anyMatch(s -> name.equalsIgnoreCase(s.getName())));
    }

    /** The seats at the host's table held by desktop or mobile Forge players. These have no session here. */
    private List<LobbySlot> appSeats() {
        final WebSession h = host;
        if (h == null) {
            return List.of();
        }
        final List<LobbySlot> seats = h.lobby().seatsOf(LobbySlotType.REMOTE);
        seats.removeIf(seat -> byId.values().stream().anyMatch(s -> s.hasGame() && seat.getName().equalsIgnoreCase(s.playerName())));
        return seats;
    }

    /** An owner's table changed. This is the only notice that a desktop or mobile player arrived or left. */
    void seatsMayHaveChanged(final WebSession owner) {
        announceTables();
        if (owner == host && !appSeats().stream().map(LobbySlot::getName).toList().equals(appSeatNames)) {
            announcePresence();
        }
    }

    /** Sends a typed line to every browser here and to the host table's netplay chat. The server keeps the lines, so chat lasts longer than any one table. */
    void say(final WebSession from, final String text) {
        final String who = from.playerName();
        if (who == null) {
            return;
        }
        spread(new ChatLine(who, text, false));
        // Desktop and mobile players at the table read netplay's chat, and relay skips the copy that comes back because the line was already sent here
        if (FServerManager.getInstance().isRunning()) {
            FServerManager.getInstance().broadcast(new MessageEvent(who, text));
        }
    }

    /** Sends every browser here a line from netplay's chat, said by a desktop or mobile player who has no session here. */
    void relay(final String from, final String text) {
        if (byId.values().stream().noneMatch(s -> from.equalsIgnoreCase(s.playerName()))) {
            spread(new ChatLine(from, text, false));
        }
    }

    private synchronized void spread(final ChatLine line) {
        said.addLast(line);
        while (said.size() > CHAT_KEPT) {
            said.removeFirst();
        }
        for (final WebSession session : byId.values()) {
            session.tell(line);
        }
    }

    /** Sends a newly arrived browser the list of who is here and the recent chat. */
    private synchronized void greet(final WebSession session) {
        session.tell(presence());
        session.tell(openTables());
        for (final ChatLine line : said) {
            session.tell(new ChatLine(line.from(), line.text(), true));
        }
    }

    /** Who is on this server. Anyone still unnamed is left out. */
    private Presence presence() {
        final List<Person> people = new ArrayList<>();
        final WebSession h = host;
        for (final WebSession session : byId.values()) {
            final String who = session.playerName();
            final boolean disconnected = !session.attached() && session.seatedAsGuest();
            if (who != null && (session.attached() || disconnected)) {
                people.add(new Person(who, session.avatarIndex(), session.doing(), session == h, disconnected, session.at() == null ? null : session.at().playerName(),
                        session.hasRoom() || session.account() != null));
            }
        }
        final List<LobbySlot> apps = appSeats();
        for (final LobbySlot seat : apps) {
            people.add(new Person(seat.getName(), seat.getAvatarIndex(), h.doing(), false, false, h.playerName(), true));
        }
        appSeatNames = apps.stream().map(LobbySlot::getName).toList();
        return new Presence(people);
    }

    void announcePresence() {
        final Presence now = presence();
        byId.values().forEach(session -> session.tell(now));
        announceTables();
    }

    /** Tells every browser except the host's that the host's seat has a new holder or is free. */
    private void announceSeat() {
        byId.values().forEach(WebSession::hostSeatChanged);
    }

    /** Tells the guests who wait for this owner's table that there is now one to join. */
    void tableOpened(final WebSession owner) {
        for (final WebSession session : byId.values()) {
            if (session != owner && session.waitsFor(owner)) {
                session.join(owner);
            }
        }
    }

    /** Tells the guests at a table that it has closed. Its server stays up, so nothing else would tell them. */
    void tableClosed(final WebSession owner) {
        for (final WebSession session : byId.values()) {
            if (session.at() == owner) {
                session.gameGone(true);
            }
        }
    }

    /** Every link that would reach this machine, most likely first. */
    List<Address> inviteUrls() {
        final List<Address> list = new ArrayList<>();
        final WebServer s = server;
        if (s == null) {
            return list;
        }
        for (final Map.Entry<String, String> e : FServerManager.getAllLocalAddresses().entrySet()) {
            list.add(new Address(e.getKey(), s.inviteUrl(e.getValue())));
        }
        // Without a forwarded port this link only reaches the router. The console still offers it to a host who forwarded the port by hand
        final String external = portForwarded ? FServerManager.getExternalAddress() : null;
        if (external != null) {
            list.add(new Address(Localizer.getInstance().getMessage("lblWebSessionsOverInternet"), s.inviteUrl(external)));
        }
        return list;
    }
}
