package app.predrop.transfer;

import org.junit.Test;
import static org.junit.Assert.*;

public class SafeFileNameTest {
    @Test public void acceptsOrdinaryCrossPlatformNames() throws Exception {
        assertEquals("report final.pdf", SafeFileName.validate("report final.pdf"));
    }

    @Test public void rejectsTraversalAndWindowsReservedNames() throws Exception {
        String[] unsafe = {"../escape.txt", "folder\\escape.txt", "CON", "nul.txt",
                "LPT1.log", "CONIN$", "CONOUT$.txt", "COM¹.log", "LPT².txt",
                "name:stream", "trailing.", "trailing "};
        for (String name : unsafe) {
            try {
                SafeFileName.validate(name);
                fail("Expected rejection for " + name);
            } catch (java.io.IOException expected) { }
        }
    }
}
