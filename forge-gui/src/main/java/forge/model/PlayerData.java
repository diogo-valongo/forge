package forge.model;

import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import forge.gamemodes.gauntlet.GauntletData;
import forge.gamemodes.limited.LimitedMatch;
import forge.gamemodes.planarconquest.ConquestController;
import forge.gamemodes.planarconquest.ConquestPreferences;
import forge.gamemodes.quest.QuestController;
import forge.gamemodes.quest.data.QuestPreferences;
import forge.gamemodes.rogue.RogueMetaProgress;
import forge.localinstance.properties.ForgePreferences;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.util.ThreadScope;

import java.io.File;

/**
 * One player's decks, saves and settings, used in place of the program's own while the thread is in that player's {@link ThreadScope}
 * (Forja-Mágica). FModel's getters return these, and the save folders of the game modes move under this player's folder.
 */
public final class PlayerData {
    /** A scope that has a player's data. */
    public interface Holder {
        /** Null while the scope works with the program's own data. */
        PlayerData playerData();
    }

    private final File dir;
    private final CardCollections decks;
    private final ForgePreferences preferences;
    private final Supplier<QuestPreferences> questPreferences;
    private final Supplier<ConquestPreferences> conquestPreferences;
    private final Supplier<QuestController> quest = Suppliers.memoize(QuestController::new);
    private final Supplier<ConquestController> conquest = Suppliers.memoize(ConquestController::new);
    private final LimitedMatch limitedMatch = new LimitedMatch();
    private volatile GauntletData gauntletData;
    private RogueMetaProgress rogueProgress;

    /** dir holds everything but the decks, which may be shared with another part of the program that already opened them. */
    public PlayerData(final File dir, final CardCollections decks) {
        this.dir = dir;
        this.decks = decks;
        final File saved = file("forge.preferences");
        final boolean fresh = !saved.exists();
        preferences = new ForgePreferences(saved.getPath());
        if (fresh) {
            // A new player starts from the program's settings, so the table's rules match its owner's
            final ForgePreferences own = FModel.programPreferences();
            for (final FPref pref : FPref.values()) {
                preferences.setPref(pref, own.getPref(pref));
            }
            preferences.setPref(FPref.PLAYER_NAME, "");
            // A cheat would earn packs, so the owner's own dev mode is not handed on
            preferences.setPref(FPref.DEV_MODE_ENABLED, false);
            for (final FPref pref : new FPref[] {FPref.UI_AVATARS, FPref.UI_SLEEVES}) {
                preferences.setPref(pref, pref.getDefault());
            }
        }
        questPreferences = Suppliers.memoize(() -> new QuestPreferences(file("quest.preferences").getPath()));
        conquestPreferences = Suppliers.memoize(() -> new ConquestPreferences(file("conquest.preferences").getPath()));
    }

    /** The current thread's player, or null when it works with the program's own data. */
    public static PlayerData current() {
        return ThreadScope.get() instanceof Holder h ? h.playerData() : null;
    }

    /** A game mode's save folder: the program's own, or the one with this name in the current player's folder. It ends with a separator, as ForgeConstants' folders do. */
    public static String folder(final String programs, final String name) {
        final PlayerData own = current();
        if (own == null) {
            return programs;
        }
        final File folder = own.file(name);
        folder.mkdirs();
        return folder.getPath() + File.separator;
    }

    private File file(final String name) {
        dir.mkdirs();
        return new File(dir, name);
    }

    CardCollections decks() {
        return decks;
    }

    ForgePreferences preferences() {
        return preferences;
    }

    QuestPreferences questPreferences() {
        return questPreferences.get();
    }

    ConquestPreferences conquestPreferences() {
        return conquestPreferences.get();
    }

    QuestController quest() {
        return quest.get();
    }

    ConquestController conquest() {
        return conquest.get();
    }

    LimitedMatch limitedMatch() {
        return limitedMatch;
    }

    GauntletData gauntletData() {
        return gauntletData;
    }

    void gauntletData(final GauntletData data) {
        gauntletData = data;
    }

    /** The player's Rogue Commander progress, read by load the first time. */
    public synchronized RogueMetaProgress rogueProgress(final java.util.function.Supplier<RogueMetaProgress> load) {
        if (rogueProgress == null) {
            rogueProgress = load.get();
        }
        return rogueProgress;
    }

    /** Reads the player's Rogue Commander progress again. */
    public synchronized void reloadRogueProgress(final java.util.function.Supplier<RogueMetaProgress> load) {
        rogueProgress = load.get();
    }
}
