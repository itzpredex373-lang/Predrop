package app.predrop.transfer;

import java.io.IOException;
import java.util.Locale;

/** Cross-platform single path-segment validation for files and ZIP entries. */
public final class SafeFileName {
    private SafeFileName() { }

    public static String validate(String value) throws IOException {
        if (value == null || value.trim().isEmpty() || value.length() > 255
                || value.equals(".") || value.equals("..")
                || value.contains("/") || value.contains("\\")
                || value.matches(".*[\\p{Cntrl}].*")
                || value.matches(".*[:*?\"<>|].*")
                || value.endsWith(".") || value.endsWith(" ")) {
            throw new IOException("Unsafe file or folder name.");
        }
        String base = value;
        int dot = base.indexOf('.');
        if (dot >= 0) base = base.substring(0, dot);
        String upper = base.trim().toUpperCase(Locale.ROOT);
        if (upper.equals("CON") || upper.equals("PRN") || upper.equals("AUX")
                || upper.equals("NUL") || upper.equals("CONIN$") || upper.equals("CONOUT$")
                || upper.matches("COM[1-9]") || upper.matches("LPT[1-9]")
                || upper.matches("COM[¹²³]") || upper.matches("LPT[¹²³]")) {
            throw new IOException("This file name is reserved on Windows.");
        }
        return value;
    }
}
