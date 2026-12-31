package forge.web.rogue;

import forge.gamemodes.rogue.AetherUpgrade;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.gamemodes.rogue.effect.AetherEffect;
import forge.web.protocol.FromBrowser.RogueAether;
import forge.web.protocol.ToBrowser.RogueAetherUpgrade;
import forge.web.protocol.ToBrowser.RogueAetherView;
import forge.web.protocol.ToBrowser.RogueWork;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The Aether on the web (Forja-Mágica): what the player keeps between runs. Echoes build and rank up Aetherworks, Aether Energy
 * limits how many are switched on, and Sparks buy the Aether's own upgrades. The rules are the progress file's, as on mobile.
 */
final class RogueAethers {
    private RogueAethers() {
    }

    static RogueAetherView view(final RogueMetaProgress progress) {
        final int level = progress.getAetherUpgradeLevel();
        final Set<AetherEffect> active = progress.getActiveAetherEffects();
        final List<RogueWork> works = new ArrayList<>();
        for (final AetherEffect work : AetherEffect.values()) {
            final int rank = progress.getAetherEffectRank(work);
            final boolean open = work.isAccessibleAt(level);
            final int cost = open ? progress.nextRankCost(work) : -1;
            works.add(new RogueWork(work.getId(), WebRogue.translated(work.getDisplayName()), WebRogue.translated(work.getDescriptionWithAllRanks(rank, level)),
                    rank, work.getEffectiveMaxRank(level), cost < 0 ? null : cost, open && progress.canAffordNextRank(work), active.contains(work),
                    open && progress.canToggleAether(work), !open));
        }
        // The Aether's own upgrades come with Descension Mode, as on mobile
        final AetherUpgrade next = progress.isDescensionModeUnlocked() ? AetherUpgrade.forLevel(level + 1) : null;
        return new RogueAetherView(progress.getTotalEchoes(), progress.getTotalSparks(), progress.getActiveAetherEffectCount(),
                progress.getActiveAetherEffectSlots(), level, AetherUpgrade.getMaxLevel(), works,
                next == null ? null : new RogueAetherUpgrade(WebRogue.translated(next.name), WebRogue.translated(next.description), next.sparkCost, next.echoCost, progress.canAffordUpgrade(next)),
                progress.isDescensionModeUnlocked());
    }

    /** Does what the page asks if the rules allow it. Answers a title and a text to tell the player, or null. */
    static String[] act(final RogueMetaProgress progress, final RogueAether ask) {
        final AetherEffect work = ask.work() == null ? null : AetherEffect.fromId(ask.work());
        switch (ask.op() == null ? "" : ask.op()) {
            case "build" -> {
                if (work != null) {
                    progress.upgradeAetherEffect(work);
                }
            }
            case "toggle" -> {
                if (work != null && progress.canToggleAether(work)) {
                    if (progress.getActiveAetherEffects().contains(work)) {
                        progress.deactivateAetherEffect(work);
                    } else {
                        progress.activateAetherEffect(work);
                    }
                }
            }
            case "upgrade" -> {
                final AetherUpgrade next = progress.isDescensionModeUnlocked() ? AetherUpgrade.forLevel(progress.getAetherUpgradeLevel() + 1) : null;
                if (next != null && progress.purchaseAetherUpgrade(next.level)) {
                    return new String[] { WebRogue.text("lblRogueAetherUpgradeUnlocked"), WebRogue.text("lblRogueUnlockedAetherUpgrade", WebRogue.translated(next.name), WebRogue.translated(next.description)) };
                }
            }
            case "reset" -> {
                final int refunded = progress.resetAetherEffects();
                if (refunded > 0) {
                    return new String[] { WebRogue.text("lblRogueAetherworksReset"), WebRogue.text("lblRogueRefundedEchoes", refunded) };
                }
            }
            default -> { }
        }
        return null;
    }
}
