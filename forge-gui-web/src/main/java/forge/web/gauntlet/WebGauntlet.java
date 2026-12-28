package forge.web.gauntlet;

import forge.LobbyPlayer;
import forge.deck.Deck;
import forge.deck.DeckType;
import forge.game.GameType;
import forge.game.Match;
import forge.game.player.RegisteredPlayer;
import forge.gamemodes.gauntlet.GauntletData;
import forge.gamemodes.gauntlet.GauntletIO;
import forge.gamemodes.gauntlet.GauntletUtil;
import forge.gamemodes.match.HostedMatch;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.player.GamePlayerUtil;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.web.WebGuiBase;
import forge.web.WebSession;
import forge.web.WebSession.GauntletPage;
import forge.web.WebSession.Menu;
import forge.web.WebSession.Playing;
import forge.web.WebSession.Stage;
import forge.web.deck.DeckCatalog;
import forge.web.match.NetplaySeat;
import forge.web.match.WebGuiGame;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.Commands;
import forge.web.protocol.FromBrowser.GauntletContest;
import forge.web.protocol.FromBrowser.GauntletDelete;
import forge.web.protocol.FromBrowser.GauntletOpen;
import forge.web.protocol.FromBrowser.GauntletQuick;
import forge.web.protocol.FromBrowser.GauntletResume;
import forge.web.protocol.FromBrowser.Plain;
import forge.web.protocol.ToBrowser.DeckSummary;
import forge.web.protocol.ToBrowser.GauntletKind;
import forge.web.protocol.ToBrowser.GauntletRound;
import forge.web.protocol.ToBrowser.GauntletRow;
import forge.web.protocol.ToBrowser.Gauntlets;
import forge.web.protocol.ToBrowser.LimitedResult;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * One session's constructed and Commander gauntlets against the computer, as desktop's Gauntlet screens play them: a quick
 * gauntlet against random decks, a saved gauntlet continued, or one of Forge's contests. Each round is a match against the
 * next opponent. A lost match ends the gauntlet. A won match is saved, so the gauntlet can be continued later.
 *
 * Kept apart from the upstream module's classes on purpose, so that syncing with upstream touches as little as possible.
 */
public final class WebGauntlet implements IHasForgeLog {
    /** The kinds of opponent deck a new gauntlet may draw from. Kinds that need downloads or the deck generation data are left out. Held apart so loading this class does not load DeckType, whose names need the localizer. */
    private static final class Kinds {
        static final List<DeckType> CONSTRUCTED = List.of(DeckType.CUSTOM_DECK, DeckType.PRECONSTRUCTED_DECK,
                DeckType.QUEST_OPPONENT_DECK, DeckType.COLOR_DECK, DeckType.STANDARD_COLOR_DECK, DeckType.MODERN_COLOR_DECK,
                DeckType.PAUPER_COLOR_DECK, DeckType.THEME_DECK);
        static final List<DeckType> COMMANDER = List.of(DeckType.COMMANDER_DECK, DeckType.PRECON_COMMANDER_DECK,
                DeckType.RANDOM_COMMANDER_DECK);
    }
    /** Desktop's quick gauntlet allows up to fifty opponents. */
    private static final int MOST_OPPONENTS = 50;

    private final WebSession session;
    private final WebGuiBase ui;
    private final NetplaySeat local;
    /** The decks the player may bring. It is refreshed each time the page is sent, and the keys the page sends back point into it. */
    private final DeckCatalog catalog = new DeckCatalog();
    private volatile boolean running;
    private volatile LimitedResult lastResult;
    private volatile LobbyPlayer matchPlayer;
    private volatile GauntletPage back;
    /** The decks saved in the browser of a player without an account. */
    private final Map<String, DeckCatalog.OnDevice> device;

    public WebGauntlet(final WebSession session, final WebGuiBase ui, final NetplaySeat local, final Map<String, DeckCatalog.OnDevice> device) {
        this.session = session;
        this.device = device;
        this.ui = ui;
        this.local = local;
    }

    public static final Commands<WebGauntlet> COMMANDS = new Commands<WebGauntlet>()
            .on(GauntletOpen.class, (g, ch, o) -> g.open(ch, o.commander()))
            .on(Plain.gauntletLeave, (g, ch, c) -> g.leavePage())
            .on(GauntletDelete.class, (g, ch, d) -> g.delete(ch, d.name()))
            // A match is started on the host UI thread, like every other match
            .on(GauntletQuick.class, (g, ch, q) -> g.ui.invokeInEdtLater(() -> g.quick(ch, q)))
            .on(GauntletResume.class, (g, ch, r) -> g.ui.invokeInEdtLater(() -> g.resume(ch, r.name())))
            .on(GauntletContest.class, (g, ch, c) -> g.ui.invokeInEdtLater(() -> g.contest(ch, c)));

    /** Whether a gauntlet's rounds are being played, so the result screen's buttons belong to it. */
    public boolean running() {
        return running;
    }

    private void open(final BrowserChannel channel, final boolean commander) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof Menu || now instanceof GauntletPage)) {
            return;
        }
        if (now instanceof GauntletPage p && p.commander() == commander || session.move(now, new GauntletPage(commander))) {
            send(channel);
        }
    }

    private void leavePage() {
        final Stage now = session.stage();
        if (now instanceof GauntletPage) {
            session.move(now, new Menu());
        }
    }

    /** Sends the page. Reading the saved gauntlets and the decks reads files, so it runs as a background task. */
    public void send(final BrowserChannel channel) {
        final boolean commander = session.stage() instanceof GauntletPage p && p.commander();
        ui.runBackgroundTask("Gauntlet", () -> channel.send(page(commander)));
    }

    private Gauntlets page(final boolean commander) {
        final List<GauntletRow> saved = new ArrayList<>();
        for (final GauntletData gd : load(GauntletIO.getGauntletFilesUnlocked(null))) {
            if (gd.isCommanderGauntlet() == commander) {
                saved.add(row(gd));
            }
        }
        final List<GauntletRow> contests = new ArrayList<>();
        if (!commander) {
            for (final GauntletData gd : load(GauntletIO.getGauntletFilesLocked())) {
                contests.add(row(gd));
            }
        }
        final List<DeckSummary> decks;
        synchronized (DeckCatalog.DECKS) {
            decks = catalog.refresh(commander ? GameType.Commander : GameType.Constructed, null, !session.keepsDecks(), device, null);
        }
        final List<GauntletKind> kinds = (commander ? Kinds.COMMANDER : Kinds.CONSTRUCTED).stream()
                .map(k -> new GauntletKind(k.name(), k.toString())).toList();
        return new Gauntlets(commander, saved, contests, decks, kinds);
    }

    private static List<GauntletData> load(final File[] files) {
        final List<GauntletData> out = new ArrayList<>();
        if (files == null) {
            return out;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (final File f : files) {
            try {
                final GauntletData gd = GauntletIO.loadGauntlet(f);
                if (gd != null && gd.getDecks() != null && !gd.getDecks().isEmpty()) {
                    out.add(gd);
                }
            } catch (final RuntimeException e) {
                netLog.warn(e, "Could not read the gauntlet {}", f.getName());
            }
        }
        return out;
    }

    /** The opponent's name. A generated deck has an English label from GauntletUtil or no name at all, so it gets one in the player's language. */
    private static String opponentName(final List<String> names, final int round, final Deck deck) {
        final String name = round < names.size() ? names.get(round) : deck.getName();
        final Localizer text = Localizer.getInstance();
        if (name == null || name.isBlank() || name.equals("Random colors deck")) {
            return text.getMessage("lblWebGauntletRandomDeck");
        }
        if (name.startsWith("Random ") && name.endsWith(" colors deck")) {
            return text.getMessage("lblWebGauntletRandomDeckOf", name.substring("Random ".length(), name.length() - " colors deck".length()));
        }
        return name;
    }

    private static GauntletRow row(final GauntletData gd) {
        final List<String> names = gd.getEventNames() == null ? List.of() : gd.getEventNames();
        final List<String> records = gd.getEventRecords() == null ? List.of() : gd.getEventRecords();
        final List<GauntletRound> rounds = new ArrayList<>();
        for (int i = 0; i < gd.getDecks().size(); i++) {
            final String name = opponentName(names, i, gd.getDecks().get(i));
            rounds.add(new GauntletRound(name, i < records.size() && records.get(i) != null ? records.get(i) : ""));
        }
        final Deck deck = gd.getUserDeck();
        return new GauntletRow(gd.getName(), gd.getDisplayName(), gd.getDecks().size(), gd.getCompleted(),
                deck == null ? null : deck.getName(), gd.getTimestamp(), rounds);
    }

    private void delete(final BrowserChannel channel, final String name) {
        if (!session.hosting() || !(session.stage() instanceof GauntletPage) || name.startsWith(GauntletIO.PREFIX_LOCKED)
                || name.contains("/") || name.contains("\\") || name.contains("..")) {
            return;
        }
        final File file = GauntletIO.getGauntletFile(name);
        // The name comes from the page, so it was checked above to name a file directly in the gauntlet folder
        if (file.isFile() && !file.delete()) {
            netLog.warn("Could not delete the gauntlet {}", name);
        }
        send(channel);
    }

    private void quick(final BrowserChannel channel, final GauntletQuick q) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof GauntletPage page)) {
            return;
        }
        final Deck deck = catalog.deck(q.deck());
        if (deck == null) {
            channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletNoDeck")));
            return;
        }
        final List<DeckType> allowed = page.commander() ? Kinds.COMMANDER : Kinds.CONSTRUCTED;
        final List<DeckType> kinds = q.kinds() == null ? List.of() : q.kinds().stream()
                .map(k -> allowed.stream().filter(a -> a.name().equals(k)).findFirst().orElse(null))
                .filter(k -> k != null).distinct().toList();
        if (kinds.isEmpty()) {
            channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletNoKinds")));
            return;
        }
        final int opponents = Math.max(1, Math.min(MOST_OPPONENTS, q.opponents()));
        final GauntletData gd;
        try {
            gd = page.commander()
                    ? GauntletUtil.createCommanderGauntlet(deck, opponents, kinds, null)
                    : GauntletUtil.createQuickGauntlet(deck, opponents, kinds, null);
        } catch (final RuntimeException e) {
            netLog.error(e, "Could not make the gauntlet");
            channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletCouldNotMake", String.valueOf(e.getMessage()))));
            return;
        }
        if (gd.getDecks().isEmpty()) {
            channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletNoOpponents")));
            return;
        }
        start(gd, page);
    }

    private void resume(final BrowserChannel channel, final String name) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof GauntletPage page)) {
            return;
        }
        final GauntletData gd = find(GauntletIO.getGauntletFilesUnlocked(null), name);
        if (gd == null || gd.getUserDeck() == null) {
            channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletNotFound", name)));
            return;
        }
        // A finished gauntlet starts again from the first opponent, as desktop does
        if (gd.getCompleted() >= gd.getDecks().size()) {
            gd.reset();
        }
        start(gd, page);
    }

    private void contest(final BrowserChannel channel, final GauntletContest c) {
        final Stage now = session.stage();
        if (!session.hosting() || !(now instanceof GauntletPage page) || page.commander()) {
            return;
        }
        final GauntletData gd = find(GauntletIO.getGauntletFilesLocked(), c.name());
        if (gd == null) {
            channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletNotFound", c.name())));
            return;
        }
        if (gd.getUserDeck() == null) {
            final Deck deck = c.deck() == null ? null : catalog.deck(c.deck());
            if (deck == null) {
                channel.send(WebSession.error(Localizer.getInstance().getMessage("lblWebGauntletNoDeck")));
                return;
            }
            gd.setUserDeck(deck);
        }
        if (gd.getCompleted() >= gd.getDecks().size()) {
            gd.reset();
        }
        start(gd, page);
    }

    private static GauntletData find(final File[] files, final String name) {
        for (final GauntletData gd : load(files)) {
            if (gd.getName().equals(name)) {
                return gd;
            }
        }
        return null;
    }

    /** Plays the gauntlet's next round. Afterwards the browser returns to the Gauntlet page. */
    private void start(final GauntletData gd, final GauntletPage page) {
        gd.stamp();
        FModel.setGauntletData(gd);
        back = page;
        running = true;
        lastResult = null;
        final List<RegisteredPlayer> players = new ArrayList<>();
        final RegisteredPlayer human = players(gd, players);
        if (!playRound(() -> gd.startRound(players, human))) {
            stop();
        }
    }

    /** The round's two players, the human first. Returns the human. */
    private static RegisteredPlayer players(final GauntletData gd, final List<RegisteredPlayer> players) {
        final Deck ai = gd.getDecks().get(gd.getCompleted());
        final RegisteredPlayer human = gd.isCommanderGauntlet() ? RegisteredPlayer.forCommander(gd.getUserDeck()) : new RegisteredPlayer(gd.getUserDeck());
        human.setPlayer(GamePlayerUtil.getGuiPlayer());
        players.add(human);
        players.add((gd.isCommanderGauntlet() ? RegisteredPlayer.forCommander(ai) : new RegisteredPlayer(ai)).setPlayer(GamePlayerUtil.createAiPlayer()));
        return human;
    }

    /** The result screen's Next round button. */
    public void next() {
        ui.invokeInEdtLater(() -> {
            final LimitedResult result = lastResult;
            final GauntletData gd = FModel.getGauntletData();
            if (!running || result == null || !result.nextRound() || gd == null) {
                return;
            }
            lastResult = null;
            final List<RegisteredPlayer> players = new ArrayList<>();
            final RegisteredPlayer human = players(gd, players);
            playRound(() -> gd.nextRound(players, human));
        });
    }

    /** Leaving ends the gauntlet's play. A won round was saved already, so the gauntlet can be continued from the page. */
    public void stop() {
        running = false;
        lastResult = null;
    }

    /** Sends a reconnecting browser the result it was last shown. */
    public void resendResult(final BrowserChannel channel) {
        final LimitedResult result = lastResult;
        if (running && result != null) {
            channel.send(result);
        }
    }

    /**
     * Opens a table where the browser sits alone, then runs start, which has GauntletData start the match there, as OfflineLimited
     * does for a Limited gauntlet. False when the match did not start.
     */
    private boolean playRound(final Runnable start) {
        final GauntletPage page = back;
        final Stage from = session.stage();
        final Playing playing = new Playing(new WebGuiGame(session.settings()), false, false, page);
        if (page == null || !session.move(from, playing)) {
            playing.gui().close();
            return false;
        }
        session.attach(playing.gui());
        playing.gui().onGameOver(this::recordGame);
        try {
            final ServerGameLobby table = local.openAlone(session.playerName(), playing.gui());
            final int seat = local.webSeat();
            ui.playSolo(new WebGuiBase.SoloTable(() -> local.server().getGui(seat), (match, rules, players, human, begin) -> {
                dress(players, human);
                begin.run();
                table.adopt(match, Map.of(human, table.getSlot(seat)));
            }));
            start.run();
            return true;
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not start the gauntlet match");
            local.endMatch();
            session.move(playing, page);
            session.tell(WebSession.error(Localizer.getInstance().getMessage("lblWebSessionMatchFailed", String.valueOf(ex.getMessage()))));
            return false;
        } finally {
            ui.playSolo(null);
        }
    }

    /** Gives the player the browser's name, avatar and sleeve, and names the opponent after its deck, as desktop's gauntlet does. */
    private void dress(final List<RegisteredPlayer> players, final RegisteredPlayer me) {
        final GauntletData gd = FModel.getGauntletData();
        for (final RegisteredPlayer player : players) {
            final LobbyPlayer dressed;
            if (player == me) {
                dressed = GamePlayerUtil.getGuiPlayer(session.playerName(), session.avatarIndex(), NetplaySeat.storedIndex(FPref.UI_SLEEVES, 0), false);
                matchPlayer = dressed;
            } else {
                final int round = gd == null ? 0 : gd.getCompleted();
                final List<String> names = gd == null || gd.getEventNames() == null ? List.of() : gd.getEventNames();
                final String name = opponentName(names, round, player.getDeck());
                dressed = GamePlayerUtil.createAiPlayer(name, NetplaySeat.storedIndex(FPref.UI_AVATARS, 1), NetplaySeat.storedIndex(FPref.UI_SLEEVES, 1));
            }
            dressed.setSleeveArtKey(player.getDeck().getSleeveArtKey());
            player.setPlayer(dressed);
        }
    }

    /**
     * A game ended. The score against the opponent is kept after every game, and the gauntlet moves on, is saved, or ends when the
     * match is over, as desktop's GauntletWinLoseController does. That controller is not used because it needs a result screen's buttons.
     */
    private void recordGame() {
        final HostedMatch hosted = local.hostedMatch();
        final LobbyPlayer me = matchPlayer;
        final GauntletData gd = FModel.getGauntletData();
        if (!running || hosted == null || gd == null || me == null) {
            return;
        }
        final Match match = hosted.getMatch();
        final int round = gd.getCompleted();
        final int rounds = gd.getDecks().size();
        final List<String> records = gd.getEventRecords() == null ? new ArrayList<>() : new ArrayList<>(gd.getEventRecords());
        while (records.size() < rounds) {
            records.add("");
        }
        final int won = match.getGamesWonBy(me);
        records.set(round, won + " - " + (match.getOutcomes().size() - won));
        gd.setEventRecords(records);
        final boolean matchOver = match.isMatchOver();
        final boolean matchWon = matchOver && match.isWonBy(me);
        if (matchOver) {
            gd.setCompleted(round + 1);
            if (matchWon && gd.getCompleted() < rounds) {
                gd.stamp();
                GauntletIO.saveGauntlet(gd);
            } else if (gd.getName().startsWith(GauntletIO.PREFIX_QUICK)) {
                // A quick gauntlet that is won or lost is over, and desktop removes its save
                final File file = GauntletIO.getGauntletFile(gd);
                if (file.isFile() && !file.delete()) {
                    netLog.warn("Could not delete the gauntlet {}", gd.getName());
                }
            } else {
                gd.reset();
            }
        }
        lastResult = new LimitedResult(round + 1, rounds, matchWon ? round + 1 : round, matchOver && !matchWon ? 1 : 0,
                matchOver, matchWon && round + 1 < rounds, false);
        session.tell(lastResult);
    }
}
