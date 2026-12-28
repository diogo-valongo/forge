package forge.web;

import forge.localinstance.properties.ForgePreferences;
import forge.localinstance.properties.ForgePreferences.FPref;
import forge.model.FModel;
import forge.util.ThreadScope;

import java.util.EnumMap;
import java.util.Map;

/** Each player's own settings are read through this class, so one player's choice does not change another player's settings. Settings only the host may change, such as dev mode and the sound set, are read from the preferences directly. */
public final class PlayerSettings {
    /** Null for a player whose settings are saved preferences. */
    private final Map<FPref, String> own;
    private final ForgePreferences saved;
    /** Whether the saved preferences are Forge's own. A player with a room has their own preferences file (Forja-Mágica). */
    private final boolean programs;

    private PlayerSettings(final Map<FPref, String> own, final ForgePreferences saved, final boolean programs) {
        this.own = own;
        this.saved = saved;
        this.programs = programs;
    }

    /** The host's settings. These are Forge's preferences, which the desktop client also uses. */
    public static PlayerSettings saved() {
        return new PlayerSettings(null, FModel.programPreferences(), true);
    }

    /** The settings of a player with their own room. They are saved with that player's data (Forja-Mágica). */
    static PlayerSettings of(final Room room) {
        final ForgePreferences[] prefs = new ForgePreferences[1];
        ThreadScope.run(room, () -> prefs[0] = FModel.getPreferences());
        return new PlayerSettings(null, prefs[0], false);
    }

    /** A guest's settings, starting from Forge's defaults. */
    static PlayerSettings fresh() {
        return new PlayerSettings(new EnumMap<>(FPref.class), null, false);
    }

    public synchronized String get(final FPref pref) {
        if (own == null) {
            return saved.getPref(pref);
        }
        final String value = own.get(pref);
        return value != null ? value : pref.getDefault();
    }

    /** Whether these are the settings of the host's seat, which are Forge's own preferences and rule the whole server. */
    boolean programs() {
        return programs;
    }

    /** Whether these are saved preferences, whose table settings rule the tables this player hosts. */
    boolean shared() {
        return own == null;
    }

    public boolean getBoolean(final FPref pref) {
        return own == null ? saved.getPrefBoolean(pref) : Boolean.parseBoolean(get(pref));
    }

    public int getInt(final FPref pref) {
        if (own == null) {
            return saved.getPrefInt(pref);
        }
        try {
            return Integer.parseInt(get(pref));
        } catch (final NumberFormatException e) {
            return Integer.parseInt(pref.getDefault());
        }
    }

    public synchronized void set(final FPref pref, final String value) {
        if (own == null) {
            saved.setPref(pref, value);
        } else {
            own.put(pref, value);
        }
    }

    public void set(final FPref pref, final boolean value) {
        set(pref, String.valueOf(value));
    }

    /** Saves what was set. Only the host's settings are kept after the process ends. A guest's browser stores its own. */
    public void save() {
        if (own == null) {
            saved.save();
        }
    }
}
