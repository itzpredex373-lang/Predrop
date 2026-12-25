package app.predrop.transfer;

import android.content.Context;
import android.net.Uri;

import androidx.documentfile.provider.DocumentFile;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** Removes only Predrop-owned stale temporary files and unqueued private share imports. */
public final class TransferCleanup {
    private static final long PARTIAL_TTL_MS = 24L * 60 * 60 * 1000;
    private static final long IMPORT_TTL_MS = 7L * 24 * 60 * 60 * 1000;

    private TransferCleanup() { }

    public static void run(Context context, long now) {
        cleanupPrivateInbox(context, now);
        cleanupDefaultPartials(context, now);
        cleanupSafPartials(context, now);
    }

    private static void cleanupPrivateInbox(Context context, long now) {
        File inbox = new File(context.getFilesDir(), "shared_inbox");
        if (!inbox.isDirectory()) return;
        Set<String> queued = new HashSet<>();
        for (Uri uri : new PendingFileQueue(context).getAll()) {
            if ("file".equals(uri.getScheme()) && uri.getPath() != null) {
                try { queued.add(new File(uri.getPath()).getCanonicalPath()); }
                catch (Exception ignored) { }
            }
        }
        File[] files = inbox.listFiles();
        if (files == null) return;
        for (File file : files) {
            try {
                if (!file.isFile() || queued.contains(file.getCanonicalPath())) continue;
                long modified = file.lastModified();
                if (modified > 0 && now - modified > IMPORT_TTL_MS) file.delete();
            } catch (Exception ignored) { }
        }
    }

    private static void cleanupDefaultPartials(Context context, long now) {
        File downloads = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
        if (downloads == null || !downloads.isDirectory()) return;
        File[] files = downloads.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile() || !name.startsWith(".") || !name.contains(".predrop-")
                    || !name.endsWith(".part")) continue;
            long modified = file.lastModified();
            if (modified > 0 && now - modified > PARTIAL_TTL_MS) file.delete();
        }
    }

    private static void cleanupSafPartials(Context context, long now) {
        Uri tree = new ReceiveLocationStore(context).getTreeUri();
        if (tree == null) return;
        try {
            DocumentFile root = DocumentFile.fromTreeUri(context, tree);
            if (root == null || !root.isDirectory() || !root.canWrite()) return;
            for (DocumentFile item : root.listFiles()) {
                String name = item.getName();
                if (item.isFile() && name != null
                        && name.matches("predrop-[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-5][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}\\.part")) {
                    long modified = item.lastModified();
                    if (modified > 0 && now - modified > PARTIAL_TTL_MS) item.delete();
                }
            }
        } catch (Exception ignored) { }
    }
}
