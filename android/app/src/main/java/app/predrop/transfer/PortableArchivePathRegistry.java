package app.predrop.transfer;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Rejects ZIP paths that collide on case-insensitive or hierarchical filesystems. */
public final class PortableArchivePathRegistry {
    private final Map<String, Boolean> paths = new TreeMap<>();

    public synchronized void add(String path, boolean directory) throws IOException {
        if (path == null || path.isEmpty() || path.startsWith("/") || path.endsWith("/")
                || path.length() > 1024) {
            throw new IOException("Invalid archive path.");
        }
        String[] segments = path.split("/", -1);
        StringBuilder normalized = new StringBuilder();
        for (String segment : segments) {
            SafeFileName.validate(segment);
            if (normalized.length() > 0) normalized.append('/');
            normalized.append(segment.toLowerCase(Locale.ROOT));
        }
        String key = normalized.toString();
        if (paths.containsKey(key)) throw new IOException("Duplicate archive path.");
        int slash = key.indexOf('/');
        while (slash >= 0) {
            String ancestor = key.substring(0, slash);
            Boolean ancestorIsDirectory = paths.get(ancestor);
            if (ancestorIsDirectory != null && !ancestorIsDirectory) {
                throw new IOException("An archive file cannot contain child paths.");
            }
            slash = key.indexOf('/', slash + 1);
        }
        if (!directory) {
            String childPrefix = key + "/";
            String next = ((TreeMap<String, Boolean>) paths).ceilingKey(childPrefix);
            if (next != null && next.startsWith(childPrefix)) {
                throw new IOException("An archive file cannot replace a folder path.");
            }
        }
        paths.put(key, directory);
    }
}
