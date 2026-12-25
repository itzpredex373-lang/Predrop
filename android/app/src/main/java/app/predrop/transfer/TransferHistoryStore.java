package app.predrop.transfer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Small persistent history without file paths, content, or credentials. */
public final class TransferHistoryStore {
    private static final String PREFS = "predrop_transfer_history_v1";
    private static final String ITEMS = "items";
    private static final int MAX_ENTRIES = 100;
    private final SharedPreferences preferences;

    public static final class Entry {
        public final String id;
        public final String direction;
        public final String fileName;
        public final long bytes;
        public final String sha256;
        public final long timestamp;
        Entry(String id, String direction, String fileName, long bytes, String sha256, long timestamp) {
            this.id = id; this.direction = direction; this.fileName = fileName;
            this.bytes = bytes; this.sha256 = sha256; this.timestamp = timestamp;
        }
    }

    public TransferHistoryStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized void record(String direction, String fileName, long bytes, String sha256) {
        if (!"SEND".equals(direction) && !"RECEIVE".equals(direction)) return;
        if (fileName == null || fileName.length() > 255 || bytes < 0
                || sha256 == null || !sha256.matches("[0-9a-fA-F]{64}")) return;
        JSONArray items = readArray();
        JSONArray next = new JSONArray();
        JSONObject item = new JSONObject();
        try {
            item.put("id", UUID.randomUUID().toString());
            item.put("direction", direction);
            item.put("name", fileName);
            item.put("bytes", bytes);
            item.put("sha256", sha256.toLowerCase(java.util.Locale.ROOT));
            item.put("time", System.currentTimeMillis());
            next.put(item);
            for (int i = 0; i < items.length() && i < MAX_ENTRIES - 1; i++) {
                JSONObject previous = items.optJSONObject(i);
                if (previous != null) next.put(previous);
            }
            preferences.edit().putString(ITEMS, next.toString()).commit();
        } catch (Exception ignored) { }
    }

    public synchronized List<Entry> list() {
        JSONArray items = readArray();
        List<Entry> result = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            result.add(new Entry(item.optString("id"), item.optString("direction"),
                    item.optString("name"), item.optLong("bytes"),
                    item.optString("sha256"), item.optLong("time")));
        }
        return Collections.unmodifiableList(result);
    }

    public synchronized boolean hasReceivedHash(String sha256) {
        if (sha256 == null || !sha256.matches("[0-9a-fA-F]{64}")) return false;
        for (Entry entry : list()) {
            if ("RECEIVE".equals(entry.direction) && sha256.equalsIgnoreCase(entry.sha256)) return true;
        }
        return false;
    }

    public synchronized void clear() {
        preferences.edit().remove(ITEMS).commit();
    }

    private JSONArray readArray() {
        try { return new JSONArray(preferences.getString(ITEMS, "[]")); }
        catch (Exception e) { return new JSONArray(); }
    }
}
