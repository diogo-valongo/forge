package forge.web;

import com.google.gson.JsonObject;
import forge.gamemodes.net.server.FServerManager;
import forge.model.CardCollections;
import forge.model.PlayerData;
import forge.util.FileUtil;
import forge.util.IHasForgeLog;

import java.io.File;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * What one player needs to host tables and play the game modes at the same time as others in this process (Forja-Mágica): their data, their
 * own netplay server, and what stands in for a program's one event thread and its dialogs. A room is the {@link forge.util.ThreadScope} of all
 * work done for its player. The main room, which holds the host's seat, is the program itself: its work has no scope and its data is Forge's own.
 */
public final class Room implements PlayerData.Holder, IHasForgeLog {
    private static final AtomicInteger ROOMS = new AtomicInteger();

    private final PlayerData data;
    /** Deleted with the room. A guest with no account has nowhere to keep saves, and its decks stay in its browser. */
    private final File temporary;
    private final FServerManager server;
    private final HostQuestions questions = new HostQuestions();
    private volatile Consumer<JsonObject> notices = notice -> { };
    /** Set while a core game mode, such as the limited gauntlet, starts a match for this room's browser. */
    private volatile WebGuiBase.SoloTable soloTable;
    private volatile Thread uiThread;
    private final ThreadPoolExecutor ui;

    private Room(final PlayerData data, final File temporary, final FServerManager server, final String thread) {
        this.data = data;
        this.temporary = temporary;
        this.server = server;
        ui = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            // Must not start with "Game": ThreadUtil.isGameThread is a name-prefix test
            final Thread t = new Thread(r, thread);
            t.setDaemon(true);
            uiThread = t;
            return t;
        });
        ui.allowCoreThreadTimeOut(data != null);
    }

    /** The room of whoever holds the host's seat. */
    static Room main() {
        return new Room(null, null, null, "WebUI");
    }

    /** A room that plays with this player's data, which is kept. */
    static Room of(final PlayerData data) {
        final int number = ROOMS.incrementAndGet();
        return new Room(data, null, FServerManager.another("room-" + number), "WebUI-" + number);
    }

    /** A room whose data is thrown away with it. */
    static Room temporary(final File dir) {
        final int number = ROOMS.incrementAndGet();
        final File decks = new File(dir, "decks");
        decks.mkdirs();
        return new Room(new PlayerData(dir, new CardCollections(decks.getPath())), dir, FServerManager.another("room-" + number), "WebUI-" + number);
    }

    @Override
    public PlayerData playerData() {
        return data;
    }

    /** The server of this room's tables. */
    FServerManager server() {
        return server == null ? FServerManager.getInstance() : server;
    }

    HostQuestions questions() {
        return questions;
    }

    Consumer<JsonObject> notices() {
        return notices;
    }

    void setNoticeSink(final Consumer<JsonObject> sink) {
        notices = sink;
        questions.setSink(sink);
    }

    WebGuiBase.SoloTable soloTable() {
        return soloTable;
    }

    void playSolo(final WebGuiBase.SoloTable table) {
        soloTable = table;
    }

    ThreadPoolExecutor ui() {
        return ui;
    }

    boolean onUiThread() {
        return Thread.currentThread() == uiThread;
    }

    /** Drops what the room kept only while it was open. Its server must have been stopped. */
    void close() {
        questions.cancel();
        ui.shutdown();
        if (temporary != null) {
            FileUtil.deleteDirectory(temporary);
        }
    }
}
