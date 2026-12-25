package app.predrop.transfer;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Persists the user's pending selection; it does not imply that a transfer has started. */
public final class PendingFileQueue {
    private static final String PREFS = "predrop_pending_queue_v1";
    private static final String ITEMS = "items";
    private static final int MAX_ITEMS = 500;
    private final SharedPreferences preferences;

    public PendingFileQueue(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized List<Uri> getAll() {
        String raw = preferences.getString(ITEMS, "[]");
        try {
            JSONArray array = new JSONArray(raw);
            List<Uri> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                String value = array.optString(i, "");
                if (value.startsWith("content://")) result.add(Uri.parse(value));
            }
            return Collections.unmodifiableList(result);
        } catch (JSONException e) {
            // Corrupt queue data must not crash the application.
            return Collections.emptyList();
        }
    }

    public synchronized void add(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return;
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
    }

    public synchronized void clear() { save(Collections.emptyList()); }

    private void save(List<Uri> items) {
        JSONArray array = new JSONArray();
        for (Uri uri : items) array.put(uri.toString());
        if (!preferences.edit().putString(ITEMS, array.toString()).commit()) {
            throw new IllegalStateException("Could not save the pending file queue.");
        }
    }
}
