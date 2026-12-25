package app.predrop.security;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.util.UUID;

/** Stable, random installation identity. This ID is not a secret or an authentication token. */
public final class InstallationIdentityStore {
    private static final String PREFS = "predrop_installation_v1";
    private static final String KEY_ID = "installation_id";
    private final SharedPreferences preferences;

    public InstallationIdentityStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized String getOrCreateId() {
        String current = preferences.getString(KEY_ID, null);
        if (isValid(current)) return current;
        // UUID.randomUUID() uses a cryptographically secure random source on Android.
        String created = UUID.randomUUID().toString();
        if (!preferences.edit().putString(KEY_ID, created).commit()) {
            throw new IllegalStateException("Could not persist Predrop installation identity.");
        }
        return created;
    }

    private boolean isValid(String value) {
        return value != null && value.matches(
                "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");
    }
}
