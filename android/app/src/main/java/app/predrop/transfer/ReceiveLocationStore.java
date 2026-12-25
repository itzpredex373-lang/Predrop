package app.predrop.transfer;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

/** Persists the user-selected SAF receive folder URI and its persistable permission. */
public final class ReceiveLocationStore {
    private static final String PREFS = "predrop_receive_location_v1";
    private static final String TREE_URI = "tree_uri";
    private final Context context;
    private final SharedPreferences preferences;

    public ReceiveLocationStore(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized void setTreeUri(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) {
            throw new IllegalArgumentException("A valid Android folder URI is required.");
        }
        Uri previous = getTreeUri();
        if (!preferences.edit().putString(TREE_URI, uri.toString()).commit()) {
            throw new IllegalStateException("Could not save receive folder.");
        }
        if (previous != null && !previous.equals(uri)) releasePermission(previous);
    }

    public synchronized Uri getTreeUri() {
        String value = preferences.getString(TREE_URI, null);
        return value == null ? null : Uri.parse(value);
    }

    /** Reset to Predrop's app-private Downloads folder and release the old SAF grant. */
    public synchronized void clear() {
        Uri previous = getTreeUri();
        if (!preferences.edit().remove(TREE_URI).commit()) {
            throw new IllegalStateException("Could not reset receive folder.");
        }
        if (previous != null) releasePermission(previous);
    }

    private void releasePermission(Uri uri) {
        for (android.content.UriPermission permission
                : context.getContentResolver().getPersistedUriPermissions()) {
            if (!uri.equals(permission.getUri())) continue;
            int flags = 0;
            if (permission.isReadPermission()) {
                flags |= android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION;
            }
            if (permission.isWritePermission()) {
                flags |= android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            }
            if (flags != 0) {
                try {
                    context.getContentResolver().releasePersistableUriPermission(uri, flags);
                } catch (SecurityException ignored) {
                    // The user or document provider may already have revoked the grant.
                }
            }
            break;
        }
    }
}
