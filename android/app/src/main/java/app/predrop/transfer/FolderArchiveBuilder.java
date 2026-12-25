package app.predrop.transfer;

import android.content.Context;
import android.net.Uri;

import androidx.documentfile.provider.DocumentFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Creates a safe ZIP representation of a user-selected SAF folder for folder sharing. */
public final class FolderArchiveBuilder {
    private static final long MAX_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 5000;
    private static final int MAX_DEPTH = 32;

    private FolderArchiveBuilder() { }

    public static File createZip(Context context, Uri treeUri, File outputDirectory) throws IOException {
        DocumentFile root = DocumentFile.fromTreeUri(context, treeUri);
        if (root == null || !root.isDirectory() || !root.canRead()) {
            throw new IOException("The selected folder cannot be read.");
        }
        if (outputDirectory == null || (!outputDirectory.exists() && !outputDirectory.mkdirs())
                || !outputDirectory.isDirectory() || !outputDirectory.canWrite()) {
            throw new IOException("Predrop cannot create the folder archive.");
        }
        String folderName = safeSegment(root.getName() == null ? "Folder" : root.getName());
        File output = new File(outputDirectory, UUID.randomUUID() + "_" + folderName + ".zip");
        Set<String> names = new HashSet<>();
        android.os.StatFs stats = new android.os.StatFs(outputDirectory.getAbsolutePath());
        long available = Math.max(0L, stats.getAvailableBytes() - 64L * 1024 * 1024);
        long maxAllowed = Math.min(MAX_TOTAL_BYTES, available);
        long[] totalBytes = {0};
        int[] entries = {0};
        boolean completed = false;
        try (ZipOutputStream zip = new ZipOutputStream(
                new BufferedOutputStream(new FileOutputStream(output, false)))) {
            zip.setLevel(Deflater.NO_COMPRESSION);
            walk(context, root, folderName + "/", zip, names, totalBytes, entries, 0, maxAllowed);
            zip.finish();
            completed = true;
            return output;
        } finally {
            if (!completed && output.exists()) output.delete();
        }
    }

    private static void walk(Context context, DocumentFile directory, String prefix,
                             ZipOutputStream zip, Set<String> names, long[] totalBytes,
                             int[] entries, int depth, long maxAllowed) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Folder nesting is too deep.");
        DocumentFile[] children;
        try { children = directory.listFiles(); }
        catch (RuntimeException e) { throw new IOException("Could not read a folder.", e); }
        if (children == null) throw new IOException("The selected folder provider returned no listing.");

        for (DocumentFile child : children) {
            if (child == null) throw new IOException("The selected folder contains an unreadable item.");
            String name = safeSegment(child.getName());
            String path = prefix + name;
            // Windows and many removable-media filesystems are case-insensitive.
            String portablePath = path.toLowerCase(java.util.Locale.ROOT);
            if (path.length() > 1024 || !names.add(portablePath)) {
                throw new IOException("Folder contains a duplicate or excessively long cross-platform path.");
            }
            if (++entries[0] > MAX_ENTRIES) throw new IOException("Folder contains too many items.");

            if (child.isDirectory()) {
                ZipEntry entry = new ZipEntry(path + "/");
                zip.putNextEntry(entry);
                zip.closeEntry();
                walk(context, child, path + "/", zip, names, totalBytes, entries, depth + 1, maxAllowed);
            } else if (child.isFile()) {
                ZipEntry entry = new ZipEntry(path);
                if (child.lastModified() > 0) entry.setTime(child.lastModified());
                zip.putNextEntry(entry);
                try (InputStream input = context.getContentResolver().openInputStream(child.getUri())) {
                    if (input == null) throw new IOException("Could not read " + name + ".");
                    byte[] buffer = new byte[64 * 1024];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (count == 0) continue;
                        if (totalBytes[0] > maxAllowed - count) {
                            throw new IOException("Folder archive exceeds the 2 GB limit.");
                        }
                        totalBytes[0] += count;
                        zip.write(buffer, 0, count);
                    }
                }
                zip.closeEntry();
            } else {
                throw new IOException("Folder contains an unsupported item: " + name);
            }
        }
    }

    private static String safeSegment(String value) throws IOException {
        return SafeFileName.validate(value);
    }
}
