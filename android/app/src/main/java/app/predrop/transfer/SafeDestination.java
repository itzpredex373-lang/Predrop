package app.predrop.transfer;

import java.io.File;
import java.io.IOException;

/** Validates destination paths and prevents path traversal outside the selected root. */
public final class SafeDestination {
    private SafeDestination() { }

    public static File resolve(File root, String requestedName) throws IOException {
        if (root == null || requestedName == null) throw new IOException("Invalid destination.");
        if (requestedName.trim().isEmpty() || requestedName.length() > 255
                || requestedName.equals(".") || requestedName.equals("..")
                || requestedName.contains("/") || requestedName.contains("\\")
                || requestedName.matches(".*[\\p{Cntrl}].*")) {
            throw new IOException("Unsafe file name.");
        }
        File canonicalRoot = root.getCanonicalFile();
        File candidate = new File(canonicalRoot, requestedName).getCanonicalFile();
        String prefix = canonicalRoot.getPath() + File.separator;
        if (!candidate.getPath().startsWith(prefix)) {
            throw new IOException("Destination escaped the selected folder.");
        }
        if (candidate.exists()) throw new IOException("A file with this name already exists.");
        return candidate;
    }

    public static File temporarySibling(File finalFile, String transferId) throws IOException {
        if (finalFile == null || transferId == null || !transferId.matches("[A-Za-z0-9-]{1,64}"))
            throw new IOException("Invalid temporary file request.");
        File parent = finalFile.getCanonicalFile().getParentFile();
        if (parent == null) throw new IOException("Invalid destination folder.");
        File temp = new File(parent, "." + finalFile.getName() + ".predrop-" + transferId + ".part").getCanonicalFile();
        if (!parent.getCanonicalPath().equals(temp.getParentFile().getCanonicalPath()))
            throw new IOException("Invalid temporary destination.");
        return temp;
    }
}
