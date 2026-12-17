package forge.web.conquest;

import forge.game.GameType;
import forge.game.GameView;
import forge.gamemodes.match.HostedMatch;
import forge.gamemodes.net.server.FServerManager;
import forge.gamemodes.net.server.ServerGameLobby;
import forge.gamemodes.planarconquest.ConquestAwardPool;
import forge.gamemodes.planarconquest.ConquestBattle;
import forge.gamemodes.planarconquest.ConquestChaosBattle;
import forge.gamemodes.planarconquest.ConquestController;
import forge.gamemodes.planarconquest.ConquestData;
import forge.gamemodes.planarconquest.ConquestEvent;
import forge.gamemodes.planarconquest.ConquestEvent.ChaosWheelOutcome;
import forge.gamemodes.planarconquest.ConquestEvent.ConquestEventRecord;
import forge.gamemodes.planarconquest.ConquestLocation;
import forge.gamemodes.planarconquest.ConquestPlane;
import forge.gamemodes.planarconquest.ConquestPlaneData;
import forge.gamemodes.planarconquest.ConquestPreferences.CQPref;
import forge.gamemodes.planarconquest.ConquestRegion;
import forge.gamemodes.planarconquest.ConquestReward;
import forge.gamemodes.planarconquest.ConquestUtil;
import forge.gui.UiCommand;
import forge.gui.interfaces.IButton;
import forge.gui.interfaces.IWinLoseView;
import forge.item.PaperCard;
import forge.localinstance.skin.FSkinProp;
import forge.model.FModel;
import forge.util.IHasForgeLog;
import forge.util.Localizer;
import forge.web.WebGuiBase;
import forge.web.match.WebGuiGame;
import forge.web.WebSession;
import forge.web.WebSession.ConquestPage;
import forge.web.WebSession.Playing;
import forge.web.WebSession.Stage;
import forge.web.match.NetplaySeat;
import forge.web.protocol.BrowserChannel;
import forge.web.protocol.ToBrowser.ConquestCard;
import forge.web.protocol.ToBrowser.ConquestCell;
import forge.web.protocol.ToBrowser.ConquestMap;
import forge.web.protocol.ToBrowser.ConquestPrize;
import forge.web.protocol.ToBrowser.ConquestPrizeCard;
import forge.web.protocol.ToBrowser.ConquestRegionRow;
import forge.web.protocol.ToBrowser.ConquestResult;
import forge.web.protocol.ToBrowser.ConquestSpot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

/**
 * The current conquest's plane map, its battles and what they give (Forja-Mágica). The rules are ConquestController's, and the
 * steps after a battle are those of the mobile app's multiverse screen: the first win at an event gives planeswalk emblems and may
 * give the region's commander, and every win spins the Chaos Wheel. Everything here runs under the conquests' lock.
 */
final class ConquestBattles implements IHasForgeLog {
    /** How long leaving a battle waits for the result of a game that has just ended. */
    private static final long SETTLE_MILLIS = 60_000L;
    private static final int CHAOS_BOOSTERS = 3;
    /** Where the Chaos Wheel stops. The mobile app spins it to a random angle. Tests set it to try one outcome. */
    static volatile Supplier<ChaosWheelOutcome> wheel = ConquestBattles::spin;

    private final WebConquest owner;
    private final WebSession session;
    private final WebGuiBase ui;
    private final NetplaySeat local;
    /** The battle being played, until its result is recorded. Written under the conquests' lock, and read under it except by leaving(). */
    private volatile Fight playing;
    /** The last battle's result, until the page has shown it. */
    private ConquestResult result;
    /** The Chaos Wheel called for a chaos battle, and it has not been fought yet. */
    private boolean chaosWaits;

    ConquestBattles(final WebConquest owner, final WebSession session, final WebGuiBase ui, final NetplaySeat local) {
        this.owner = owner;
        this.session = session;
        this.ui = ui;
        this.local = local;
    }

    /** A battle in progress. view stands for the mobile app's result screen, whose buttons the rules read. */
    private static final class Fight {
        private final ConquestBattle battle;
        private final HostedMatch match;
        private final Buttons view = new Buttons();
        /** The player is walking out of a match that is not over, so the game that ends with it has no result of its own. */
        private volatile boolean walkout;
        /** Games that have ended and whose result is not recorded yet. Leaving the match waits for them. */
        private int ending;

        Fight(final ConquestBattle battle, final HostedMatch match) {
            this.battle = battle;
            this.match = match;
        }
    }

    static ChaosWheelOutcome spin() {
        return ChaosWheelOutcome.getWheelOutcome(ThreadLocalRandom.current().nextFloat() * 359.9f);
    }

    private static String text(final String key, final Object... args) {
        return Localizer.getInstance().getMessage(key, args);
    }

    ConquestResult result() {
        return result;
    }

    void resultSeen() {
        result = null;
    }

    /** Another conquest was made the current one, or the current one is gone. What the last battle left behind was its own. */
    void forget() {
        result = null;
        chaosWaits = false;
    }

    /** True while a chaos battle the wheel called for is still to be fought. The page then offers nothing else. */
    boolean chaosWaits() {
        return chaosWaits;
    }

    // ---- The map ----

    /** The current plane's events as the mobile app's grid shows them, and the event the planeswalker stands on. */
    ConquestMap map(final ConquestData model) {
        final ConquestPlane plane = model.getCurrentPlane();
        final ConquestPlaneData data = model.getCurrentPlaneData();
        final List<ConquestRegionRow> regions = new ArrayList<>();
        final List<ConquestCell> cells = new ArrayList<>();
        int index = 0;
        for (final ConquestRegion region : plane.getRegions()) {
            regions.add(new ConquestRegionRow(region.getName(), region.getColorSet().getSymbolsString(), art(region)));
            for (int row = 0; row < plane.getRowsPerRegion(); row++) {
                for (int col = 0; col < plane.getCols(); col++) {
                    final ConquestEventRecord record = data.getEventRecord(index, row, col);
                    final boolean conquered = record != null && record.hasConquered();
                    final boolean open = conquered || reachable(plane, data, index, row, col);
                    final ConquestEvent event = plane.getEvent(new ConquestLocation(plane, index, row, col));
                    final PaperCard avatar = open ? event.getAvatarCard() : null;
                    cells.add(new ConquestCell(index, row, col, conquered ? record.getHighestConqueredTier() : -1, open,
                            open ? event.getName() : null, avatar == null ? null : avatar.getImageKey(false),
                            record == null ? 0 : record.getTotalWins(), record == null ? 0 : record.getTotalLosses()));
                }
            }
            index++;
        }
        final ConquestLocation here = model.getCurrentLocation();
        final ConquestEvent event = here.getEvent();
        final ConquestEventRecord record = data.getEventRecord(here);
        final List<String> variants = new ArrayList<>();
        for (final GameType variant : event.getVariants()) {
            variants.add(variant.toString());
        }
        final PaperCard avatar = event.getAvatarCard();
        final String about = event.getDescription();
        final ConquestSpot spot = new ConquestSpot(here.getRegionIndex(), here.getRow(), here.getCol(), event.getName(), here.getRegion().getName(),
                variants, event.getOpponentName(), avatar == null ? null : new ConquestCard(avatar.getName(), avatar.getImageKey(false)),
                about == null || about.isBlank() ? null : about, record != null && record.hasConquered(),
                record == null ? 0 : record.getTotalWins(), record == null ? 0 : record.getTotalLosses());
        final String notice = !plane.hasExcludedCards() ? null
                : text(plane.ignoresExcludedSets() ? "lblPlaneIgnoresExcludedSets" : "lblPlaneRewardsChangedByExclusions");
        return new ConquestMap(plane.getName().replace('_', ' '), plane.getRowsPerRegion(), plane.getCols(), regions, cells, spot, notice);
    }

    /** The mobile app lifts the fog from the plane's first event and from every event beside a conquered one. */
    private static boolean reachable(final ConquestPlane plane, final ConquestPlaneData data, final int region, final int row, final int col) {
        if (region == 0 && row == 0 && col == 0) {
            return true;
        }
        for (final ConquestLocation beside : ConquestLocation.getNeighbors(plane, region, row, col)) {
            if (data.hasConquered(beside)) {
                return true;
            }
        }
        return false;
    }

    /** The key of the card whose art stands for the region, found as the mobile app finds it. */
    private static String art(final ConquestRegion region) {
        final String name = region.getArtCardName();
        if (name == null) {
            return null;
        }
        PaperCard card = region.getCardPool().getCard(name);
        if (card == null) {
            card = FModel.getMagicDb().getCommonCards().getUniqueByName(name);
        }
        return card == null ? null : card.getImageKey(false);
    }

    /** Moves the planeswalker along a path of conquered events, as a tap on the mobile app's grid does. The problem to tell, or null. */
    String move(final ConquestData model, final int region, final int row, final int col) {
        final ConquestPlane plane = model.getCurrentPlane();
        if (chaosWaits || region < 0 || region >= plane.getRegions().size() || row < 0 || row >= plane.getRowsPerRegion()
                || col < 0 || col >= plane.getCols()) {
            return text("lblWebConquestCantMove");
        }
        final ConquestLocation to = new ConquestLocation(plane, region, row, col);
        if (to.equals(model.getCurrentLocation())) {
            return null;
        }
        final List<ConquestLocation> path = model.getPath(to);
        if (path == null) {
            return text("lblWebConquestCantMove");
        }
        // A plane that the event left behind opened for a while closes as the planeswalker moves on
        final String secret = model.getCurrentLocation().getEvent().getTemporaryUnlock();
        if (secret != null) {
            ConquestUtil.setPlaneTemporarilyAccessible(secret, false);
        }
        model.setCurrentLocation(to);
        model.saveData();
        return null;
    }

    // ---- Battles ----

    /** Starts the battle against the event the planeswalker stands on, or the chaos battle the wheel called for, on the browser's own table. */
    void start(final boolean chaos) {
        final Stage from = session.stage();
        if (!session.hosting() || !(from instanceof ConquestPage page)) {
            return;
        }
        final ConquestBattle battle;
        synchronized (WebConquest.LOCK) {
            final ConquestData model = WebConquest.current();
            if (model == null || playing != null || chaos != chaosWaits) {
                return;
            }
            final String problem = WebConquest.deckProblem(model.getSelectedCommander());
            if (problem != null) {
                session.tell(WebSession.error(problem));
                return;
            }
            // A battle that never reached its end would keep the next one from starting
            FModel.getConquest().finishEvent(new Buttons());
            final ConquestLocation here = model.getCurrentLocation();
            battle = chaos ? new ConquestChaosBattle() : here.getEvent().createBattle(here, 0);
            result = null;
        }
        final Playing stage = new Playing(new WebGuiGame(session.settings()), false, false, page);
        if (!session.move(from, stage)) {
            stage.gui().close();
            return;
        }
        session.attach(stage.gui());
        try {
            final ServerGameLobby table = local.openAlone(session.playerName(), stage.gui());
            final int seat = local.webSeat();
            ui.playSolo(new WebGuiBase.SoloTable(() -> FServerManager.getInstance().getGui(seat), (match, rules, players, human, begin) -> {
                final Fight fight = new Fight(battle, match);
                synchronized (WebConquest.LOCK) {
                    playing = fight;
                    chaosWaits = false;
                }
                // The conquest's result screen runs after every game of the match, as in the mobile app
                match.setEndGameHook(() -> gameEnded(fight));
                begin.run();
                table.adopt(match, Map.of(human, table.getSlot(seat)));
            }));
            // The mobile app's own start: the decks, the event's variants, the planeswalkers and the planes
            FModel.getConquest().startBattle(battle);
            if (playing == null) {
                throw new IllegalStateException("the battle did not start");
            }
        } catch (final RuntimeException ex) {
            netLog.error(ex, "Could not start the conquest battle");
            synchronized (WebConquest.LOCK) {
                playing = null;
                FModel.getConquest().finishEvent(new Buttons());
            }
            local.endMatch();
            session.move(stage, page);
            session.tell(WebSession.error(text("lblWebSessionMatchFailed", String.valueOf(ex.getMessage()))));
        } finally {
            ui.playSolo(null);
        }
    }

    /** True while a battle's match is open. */
    boolean inBattle() {
        return playing != null;
    }

    /** A game of the battle ended. Its result is recorded off the game's thread, because that writes the conquest's file. */
    private void gameEnded(final Fight fight) {
        final GameView game = fight.match.getGameView();
        // A game that ends because the player walked out has no result of its own. The walkout settles the battle
        if (game == null || fight.walkout) {
            return;
        }
        synchronized (WebConquest.LOCK) {
            fight.ending++;
        }
        ui.runBackgroundTask("Conquest battle", () -> {
            synchronized (WebConquest.LOCK) {
                try {
                    // The player left the match first, and that has settled the battle
                    if (playing != fight) {
                        return;
                    }
                    FModel.getConquest().showGameOutcome(game, fight.view);
                    if (game.isMatchOver()) {
                        settle(fight, false);
                    }
                } catch (final RuntimeException ex) {
                    netLog.error(ex, "Could not record the conquest battle");
                } finally {
                    fight.ending--;
                    WebConquest.LOCK.notifyAll();
                }
            }
        });
    }

    /**
     * The player is about to leave the battle's match. This is called before the match is ended: ending a game in progress names
     * a winner, who can be the player. It takes no lock, as WebQuest.leaving() takes none.
     */
    void leaving() {
        final Fight fight = playing;
        if (fight != null) {
            final GameView game = fight.match.getGameView();
            if (game == null || !game.isMatchOver()) {
                fight.walkout = true;
            }
        }
    }

    /**
     * The player left the battle's match. A battle that is not over counts as lost, as conceding it does in the mobile app. The
     * page is sent in the same step, so that it shows the result. channel is null when no browser is there to show it.
     */
    void leftMatch(final BrowserChannel channel) {
        ui.runBackgroundTask("Conquests", () -> {
            synchronized (WebConquest.LOCK) {
                Fight fight = playing;
                final long until = System.currentTimeMillis() + SETTLE_MILLIS;
                while (fight != null && fight.ending > 0 && System.currentTimeMillis() < until) {
                    try {
                        WebConquest.LOCK.wait(Math.max(1, until - System.currentTimeMillis()));
                    } catch (final InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    fight = playing;
                }
                if (fight != null) {
                    try {
                        walkedOut(fight);
                    } catch (final RuntimeException ex) {
                        netLog.error(ex, "Could not record the conquest battle");
                        playing = null;
                    }
                }
                if (channel != null) {
                    owner.sendPage(channel);
                }
            }
        });
    }

    private void walkedOut(final Fight fight) {
        final ConquestController conquest = FModel.getConquest();
        final ConquestData model = conquest.getModel();
        final GameView game = fight.match.getGameView();
        if (game == null) {
            // No game was ever started, so there is nothing to lose
            conquest.finishEvent(fight.view);
            playing = null;
        } else if (!fight.walkout && game.isMatchOver()) {
            // The match ended and the player left before its result was recorded
            conquest.showGameOutcome(game, fight.view);
            settle(fight, false);
        } else {
            if (!(fight.battle instanceof ConquestChaosBattle)) {
                model.addLoss(fight.battle);
                model.resetNewCards();
                model.saveData();
            } else if (!fight.view.proceed.isVisible()) {
                // Between the games of a chaos battle the rules record the loss themselves as the battle is finished
                model.getChaosBattleRecord().addLoss();
                model.saveData();
            }
            settle(fight, true);
        }
    }

    /** Ends the battle as the mobile app's multiverse screen does when the player comes back to it, and keeps what to show on the page. */
    private void settle(final Fight fight, final boolean left) {
        final ConquestController conquest = FModel.getConquest();
        final ConquestData model = conquest.getModel();
        final ConquestBattle battle = fight.battle;
        final List<ConquestPrize> prizes = new ArrayList<>();
        boolean chaosNext = false;
        try {
            conquest.finishEvent(fight.view);
            if (battle.wasConquered() && battle instanceof ConquestChaosBattle chaos) {
                boosters(model, chaos.getAwardPool(), CHAOS_BOOSTERS, prizes);
            } else if (battle.wasConquered()) {
                final ConquestLocation where = battle.getLocation();
                final ConquestEventRecord record = model.getCurrentPlaneData().getEventRecord(where);
                if (record.getWins(battle.getTier()) == 1 && record.getHighestConqueredTier() == battle.getTier()) {
                    final int emblems = FModel.getConquestPreferences().getPrefInt(CQPref.PLANESWALK_CONQUER_EMBLEMS);
                    model.rewardPlaneswalkEmblems(emblems);
                    final ConquestReward commander = conquest.awardRegionCommander(where);
                    model.saveData();
                    prizes.add(new ConquestPrize(text("lblWebConquestPrizeFirst"), text("lblWebConquestPrizeEmblems", emblems), List.of()));
                    if (commander != null) {
                        prizes.add(new ConquestPrize(text("lblWebConquestPrizeCommander", where.getRegion().getName()), null, List.of(card(commander))));
                    }
                }
                chaosNext = spinWheel(model, prizes);
            }
        } catch (final RuntimeException ex) {
            // A reward that failed must not lose the win itself
            netLog.error(ex, "A conquest reward failed");
        }
        result = new ConquestResult(battle.getEventName(), battle.getOpponentName(), battle.wasConquered(), left,
                battle instanceof ConquestChaosBattle, List.copyOf(prizes), chaosNext);
        chaosWaits = chaosNext;
        playing = null;
    }

    /** The Chaos Wheel, as the mobile app pays its outcomes. True when it calls for a chaos battle. */
    private static boolean spinWheel(final ConquestData model, final List<ConquestPrize> prizes) {
        final ConquestController conquest = FModel.getConquest();
        final int shards = FModel.getConquestPreferences().getPrefInt(CQPref.AETHER_WHEEL_SHARDS);
        final String title = text("lblWebConquestWheel");
        switch (wheel.get()) {
        case BOOSTER:
            prizes.add(new ConquestPrize(title, text("lblWebConquestWheelBooster"), List.of()));
            boosters(model, model.getCurrentPlane().getAwardPool(), 1, prizes);
            return false;
        case DOUBLE_BOOSTER:
            prizes.add(new ConquestPrize(title, text("lblWebConquestWheelBoosters"), List.of()));
            boosters(model, model.getCurrentPlane().getAwardPool(), 2, prizes);
            return false;
        case SHARDS:
            prizes.add(new ConquestPrize(title, text("lblWebConquestWheelShards", shards), List.of()));
            model.rewardAEtherShards(shards);
            model.saveData();
            return false;
        case DOUBLE_SHARDS:
            prizes.add(new ConquestPrize(title, text("lblWebConquestWheelShards", 2 * shards), List.of()));
            model.rewardAEtherShards(2 * shards);
            model.saveData();
            return false;
        case PLANESWALK:
            if (model.getUnlockedPlaneCount() == model.getAccessiblePlaneCount()) {
                // With every plane unlocked the emblems are worth nothing, and chaos comes instead
                prizes.add(new ConquestPrize(title, text("lblAllPlanesUnlockedNotify"), List.of()));
                return true;
            }
            final int emblems = FModel.getConquestPreferences().getPrefInt(CQPref.PLANESWALK_WHEEL_EMBLEMS);
            prizes.add(new ConquestPrize(title, text("lblWebConquestPrizeEmblems", emblems), List.of()));
            model.rewardPlaneswalkEmblems(emblems);
            model.saveData();
            return false;
        default:
            prizes.add(new ConquestPrize(title, text("lblChaosApproaching"), List.of()));
            return true;
        }
    }

    /** Opens boosters from the pool. Cards already owned turn into Aether shards, which are summed up after the last booster. */
    private static void boosters(final ConquestData model, final ConquestAwardPool pool, final int count, final List<ConquestPrize> prizes) {
        final int before = model.getAEtherShards();
        for (int number = 1; number <= count; number++) {
            final List<ConquestPrizeCard> cards = new ArrayList<>();
            for (final ConquestReward reward : FModel.getConquest().awardBooster(pool)) {
                cards.add(card(reward));
            }
            prizes.add(new ConquestPrize(count == 1 ? text("lblWebConquestPrizeBooster") : text("lblWebConquestPrizeBoosterOf", number, count), null, cards));
        }
        final int shards = model.getAEtherShards() - before;
        if (shards > 0) {
            prizes.add(new ConquestPrize(text("lblReceivedAetherShardsForDuplicateCards"), text("lblWebConquestShardsLine", shards), List.of()));
        }
        model.saveData();
    }

    private static ConquestPrizeCard card(final ConquestReward reward) {
        final PaperCard card = reward.getCard();
        return new ConquestPrizeCard(card.getName(), card.getImageKey(false), card.getRarity().name(), reward.getReplacementShards());
    }

    /** The mobile app's result screen as the conquest's rules use it: they only show, hide and name its buttons. */
    private static final class Buttons implements IWinLoseView<IButton> {
        private final Button proceed = new Button();
        private final Button restart = new Button();
        private final Button quit = new Button();

        @Override public IButton getBtnContinue() { return proceed; }
        @Override public IButton getBtnRestart() { return restart; }
        @Override public IButton getBtnQuit() { return quit; }
        @Override public void hide() { }
        @Override public void showRewards(final Runnable runnable) { runnable.run(); }
        @Override public void showCards(final String title, final List<PaperCard> cards) { }
        @Override public void showMessage(final String message, final String title, final FSkinProp icon) { }
    }

    private static final class Button implements IButton {
        private boolean visible;
        private String text = "";

        @Override public boolean isSelected() { return false; }
        @Override public void setSelected(final boolean b0) { }
        @Override public boolean requestFocusInWindow() { return false; }
        @Override public void setCommand(final UiCommand command0) { }
        @Override public void setImage(final FSkinProp color) { }
        @Override public void setTextColor(final int r, final int g, final int b) { }
        @Override public boolean isEnabled() { return true; }
        @Override public void setEnabled(final boolean b0) { }
        @Override public boolean isVisible() { return visible; }
        @Override public void setVisible(final boolean b0) { visible = b0; }
        @Override public String getText() { return text; }
        @Override public void setText(final String text0) { text = text0; }
        @Override public void setToolTipText(final String s0) { }
        @Override public String getToolTipText() { return ""; }
    }
}
