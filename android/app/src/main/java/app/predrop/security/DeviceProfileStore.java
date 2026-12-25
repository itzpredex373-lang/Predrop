package app.predrop.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

/** User-configurable public label for this Predrop installation; never used as identity. */
public final class DeviceProfileStore {
    private static final String PREFS = "predrop_device_profile_v1";
    private static final String KEY_DISPLAY_NAME = "display_name";
    private final SharedPreferences preferences;

    public DeviceProfileStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized boolean hasCustomDisplayName() {\n        String saved = preferences.getString(KEY_DISPLAY_NAME, null);\n        return saved != null && !saved.trim().isEmpty();\n    }\n\n    public synchronized String getDisplayName() {
        String saved = preferences.getString(KEY_DISPLAY_NAME, null);
        if (saved != null && !saved.trim().isEmpty()) return sanitize(saved);
        String model = Build.MODEL == null ? "Android device" : Build.MODEL;
        return sanitize(model);
    }

    public synchronized void setDisplayName(String name) {
        String clean = sanitize(name);
        if (clean.isEmpty()) throw new IllegalArgumentException("Enter a device name.");
        if (!preferences.edit().putString(KEY_DISPLAY_NAME, clean).commit()) {
            throw new IllegalStateException("Could not save the device name.");
        }
    }

    private static String sanitize(String value) {
        if (value == null) return "";
        String clean = value.replaceAll("[\\p{Cntrl}]", "").trim();
        if (clean.length() > 40) clean = clean.substring(0, 40).trim();
        return clean;
    }
}
