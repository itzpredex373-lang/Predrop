package app.predrop.transfer;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.io.File;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.UUID;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Persists the user's pending selection; it does not imply that a transfer has started. */
public final class PendingFileQueue {
    private static final String PREFS = "predrop_pending_queue_v1";
    private static final String ITEMS = "items";
    private static final String TRANSFER_IDS = "transfer_ids";
    private static final int MAX_ITEMS = 500;
    private final SharedPreferences preferences;
    private final File sharedInbox;

    public PendingFileQueue(Context context) {
        Context app = context.getApplicationContext();
        preferences = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        sharedInbox = new File(app.getFilesDir(), "shared_inbox");
    }

    public synchronized List<Uri> getAll() {
        String raw = preferences.getString(ITEMS, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            List<Uri> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                String value = array.optString(i, "");
                Uri uri = Uri.parse(value);
                if ("content".equals(uri.getScheme()) || isOwnedFile(uri)) result.add(uri);
            }
            return Collections.unmodifiableList(result);
        } catch (JSONException e) {
            // Corrupt queue data must not crash the application.
            return Collections.emptyList();
        }
    }

    public synchronized void add(Uri uri) {
        if (uri == null || (!"content".equals(uri.getScheme()) && !isOwnedFile(uri))) return;
        List<Uri> items = new ArrayList<>(getAll());
        if (items.contains(uri)) return;
        if (items.size() >= MAX_ITEMS) throw new IllegalStateException("The pending queue is full.");
        items.add(uri);
        save(items);
    }

    public synchronized void remove(Uri uri) {
        List<Uri> items = new ArrayList<>(getAll());
        items.remove(uri);
        save(items);
        removeTransferId(uri);
    }

    /** Stable ID lets a retry continue the same receiver-side partial file. */
    public synchronized String getOrCreateTransferId(Uri uri) {
        if (uri == null) throw new IllegalArgumentException("A source URI is required.");
        JSONObject ids = readTransferIds();
        String key = uri.toString();
        String existing = ids.optString(key, "");
        if (existing.matches("[A-Za-z0-9-]{1,64}")) return existing;
        String created = UUID.randomUUID().toString();
        try {
            ids.put(key, created);
            if (!preferences.edit().putString(TRANSFER_IDS, ids.toString()).commit()) {
                throw new IllegalStateException("Could not save transfer recovery ID.");
            }
        } catch (JSONException e) {
            throw new IllegalStateException("Could not save transfer recovery ID.", e);
        }
        return created;
    }

    private synchronized void removeTransferId(Uri uri) {
        if (uri == null) return;
        JSONObject ids = readTransferIds();
        ids.remove(uri.toString());
        preferences.edit().putString(TRANSFER_IDS, ids.toString()).commit();
    }

    private JSONObject readTransferIds() {
        try { return new JSONObject(preferences.getString(TRANSFER_IDS, "{}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    public synchronized void clear() {
        save(Collections.emptyList());
        preferences.edit().remove(TRANSFER_IDS).commit();
    }

    private boolean isOwnedFile(Uri uri) {
        if (uri == null || !"file".equals(uri.getScheme()) || uri.getPath() == null) return false;
        try {
            String root = sharedInbox.getCanonicalPath() + File.separator;
            return new File(uri.getPath()).getCanonicalPath().startsWith(root);
        } catch (Exception e) { return false; }
    }

    private void save(List<Uri> items) {
        JSONArray array = new JSONArray();
        for (Uri uri : items) array.put(uri.toString());
        if (!preferences.edit().putString(ITEMS, array.toString()).commit()) {
            throw new IllegalStateException("Could not save the pending file queue.");
        }
    }
}
