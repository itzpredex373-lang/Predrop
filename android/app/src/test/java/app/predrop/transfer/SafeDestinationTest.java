package app.predrop.transfer;

import org.junit.Test;
import java.io.File;
import static org.junit.Assert.*;

public class SafeDestinationTest {
    @Test public void resolvesSafeSiblingInsideRoot() throws Exception {
        File root = new File(System.getProperty("java.io.tmpdir"), "predrop-safe-test");
        root.mkdirs();
        File result = SafeDestination.resolve(root, "photo.jpg");
        assertEquals(root.getCanonicalFile(), result.getParentFile());
    }

    @Test(expected = java.io.IOException.class)
    public void rejectsTraversal() throws Exception {
        File root = new File(System.getProperty("java.io.tmpdir"), "predrop-safe-test");
        root.mkdirs();
        SafeDestination.resolve(root, "../escape.txt");
    }

    @Test(expected = java.io.IOException.class)
    public void rejectsAbsolutePath() throws Exception {
        File root = new File(System.getProperty("java.io.tmpdir"), "predrop-safe-test");
        root.mkdirs();
        SafeDestination.resolve(root, "/tmp/escape.txt");
    }
}
