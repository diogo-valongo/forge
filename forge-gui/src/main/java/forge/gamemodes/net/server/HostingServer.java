package forge.gamemodes.net.server;

import forge.gamemodes.match.input.InputSynchronized;
import forge.player.PlayerControllerHuman;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The servers this process is hosting, if any. The web version hosts one per room (Forja-Mágica). Match and input code ask here instead of
 * calling {@link FServerManager#getInstance()}, so a game that never hosts never loads
 * the network stack.
 */
public final class HostingServer {

    @FunctionalInterface
    public interface AfkTimeout {
        AfkTimeout NOOP = () -> {};
        void cancel();
    }

    /** What match and input code need from a running server. */
    public interface Server {
        AfkTimeout armAfkTimeout(PlayerControllerHuman controller, InputSynchronized input);
    }

    private static final List<Server> ACTIVE = new CopyOnWriteArrayList<>();

    private HostingServer() {
    }

    static void add(final Server server) {
        ACTIVE.add(server);
    }

    static void remove(final Server server) {
        ACTIVE.remove(server);
    }

    public static boolean isHosting() {
        return !ACTIVE.isEmpty();
    }

    public static AfkTimeout armAfkTimeout(final PlayerControllerHuman controller, final InputSynchronized input) {
        for (final Server server : ACTIVE) {
            // Each server arms a timeout only for its own match
            final AfkTimeout armed = server.armAfkTimeout(controller, input);
            if (armed != AfkTimeout.NOOP) {
                return armed;
            }
        }
        return AfkTimeout.NOOP;
    }
}
