package forge.gamemodes.net.server;

import forge.gamemodes.net.GameProtocolHandler;
import forge.util.IHasForgeLog;
import forge.gamemodes.net.IRemote;
import forge.gamemodes.net.ProtocolMethod;
import forge.gamemodes.net.ReplyPool;
import forge.gui.interfaces.IGuiGame;
import forge.interfaces.IGameController;
import forge.player.PlayerControllerHuman;
import io.netty.channel.ChannelHandlerContext;

final class GameServerHandler extends GameProtocolHandler<IGameController> implements IHasForgeLog {

    private final FServerManager server;

    GameServerHandler(final FServerManager server) {
        super(false);
        this.server = server;
    }

    private RemoteClient getClient(final ChannelHandlerContext ctx) {
        return server.getClient(ctx.channel());
    }

    @Override
    protected ReplyPool getReplyPool(final ChannelHandlerContext ctx) {
        return getClient(ctx).getReplyPool();
    }

    @Override
    protected IRemote getRemote(final ChannelHandlerContext ctx) {
        return getClient(ctx);
    }

    @Override
    protected IGameController getToInvoke(final ChannelHandlerContext ctx) {
        final RemoteClient client = getClient(ctx);
        if (client == null) {
            return null;
        }
        final IGameController seated = server.getController(client.getIndex());
        return seated != null ? seated : startingController(client);
    }

    /**
     * The lobby learns its players' controllers only after the match has started, but a quick client answers openView before that. Its first
     * messages set how it plays (auto-pass, stops, highlights), and without this they were dropped and the whole game ignored them.
     */
    private IGameController startingController(final RemoteClient client) {
        final RemoteClientGuiGame gui = client.getGui();
        if (gui != null) {
            for (final IGameController c : gui.getOriginalGameControllers()) {
                if (c instanceof PlayerControllerHuman pch && !pch.getGame().isGameOver()) {
                    return c;
                }
            }
        }
        return null;
    }

    @Override
    protected void beforeCall(final ChannelHandlerContext ctx, final ProtocolMethod protocolMethod, final Object[] args) {
        if (protocolMethod == ProtocolMethod.requestResync) {
            RemoteClient client = getClient(ctx);
            if (client != null) {
                IGuiGame gui = server.getGui(client.getIndex());
                if (gui instanceof RemoteClientGuiGame netGui) {
                    netLog.debug("[DeltaSync] Resync requested by client {}, deferring to game thread", client.getIndex());
                    netGui.setResyncPending();
                } else {
                    netLog.warn("[DeltaSync] GUI is not RemoteClientGuiGame, cannot resync client {}", client.getIndex());
                }
            }
        }
    }

}
