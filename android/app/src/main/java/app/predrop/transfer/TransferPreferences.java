package app.predrop.transfer;

import android.content.Context;
import android.content.SharedPreferences;

/** Real, persisted transfer tuning options used by the transfer pipeline. */
public final class TransferPreferences {
    public static final String BATTERY_SAVER = "Battery saver";
    public static final String BALANCED = "Balanced";
    public static final String PERFORMANCE = "Performance";
    private static final String PREFS = "predrop_transfer_preferences_v1";
    private static final String KEY_PROFILE = "optimization_profile";
    private static final String KEY_AUTO_RECEIVE = "auto_start_receiving";
    private static final String KEY_RECEIVING_ENABLED = "receiving_enabled";
    private final SharedPreferences preferences;

    public TransferPreferences(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getProfile() {
        String value = preferences.getString(KEY_PROFILE, BALANCED);
        if (BATTERY_SAVER.equals(value) || PERFORMANCE.equals(value)) return value;
        return BALANCED;
    }

    public void setProfile(String value) {
        if (!BATTERY_SAVER.equals(value) && !BALANCED.equals(value) && !PERFORMANCE.equals(value)) {
            throw new IllegalArgumentException("Choose a supported optimization profile.");
        }
        if (!preferences.edit().putString(KEY_PROFILE, value).commit()) {
            throw new IllegalStateException("Could not save optimization profile.");
        }
    }

    public int getBufferSizeBytes() {
        String profile = getProfile();
        if (BATTERY_SAVER.equals(profile)) return 32 * 1024;
        if (PERFORMANCE.equals(profile)) return 128 * 1024;
        return 64 * 1024;
    }

    public boolean isAutoStartReceiving() {
        return preferences.getBoolean(KEY_AUTO_RECEIVE, false);
    }

    /** Persist explicit receive state so a sticky service restart restores only receiving mode. */
    public boolean isReceivingEnabled() {
        return preferences.getBoolean(KEY_RECEIVING_ENABLED, false);
    }

    public void setReceivingEnabled(boolean enabled) {
        if (!preferences.edit().putBoolean(KEY_RECEIVING_ENABLED, enabled).commit()) {
            throw new IllegalStateException("Could not save receiving state.");
        }
    }

    public void setAutoStartReceiving(boolean enabled) {
        if (!preferences.edit().putBoolean(KEY_AUTO_RECEIVE, enabled).commit()) {
            throw new IllegalStateException("Could not save auto-start setting.");
        }
    }
}
