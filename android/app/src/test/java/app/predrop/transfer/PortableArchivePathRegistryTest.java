package app.predrop.transfer;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class PortableArchivePathRegistryTest {
    @Test public void allowsNormalNestedFilesUnderDirectory() throws Exception {
        PortableArchivePathRegistry paths = new PortableArchivePathRegistry();
        paths.add("Folder/photos", true);
        paths.add("Folder/photos/image.jpg", false);
        paths.add("Folder/readme.txt", false);
    }

    @Test public void rejectsCaseInsensitiveDuplicates() throws Exception {
        PortableArchivePathRegistry paths = new PortableArchivePathRegistry();
        paths.add("Folder/Photo.jpg", false);
        try {
            paths.add("folder/photo.JPG", false);
            fail("Case-insensitive duplicate must be rejected.");
        } catch (IOException expected) { }
    }

    @Test public void rejectsFileUsedAsParentDirectory() throws Exception {
        PortableArchivePathRegistry paths = new PortableArchivePathRegistry();
        paths.add("Folder/data", false);
        try {
            paths.add("Folder/data/child.txt", false);
            fail("A file cannot be a parent path.");
        } catch (IOException expected) { }
    }

    @Test public void rejectsFileReplacingExistingDirectoryTree() throws Exception {
        PortableArchivePathRegistry paths = new PortableArchivePathRegistry();
        paths.add("Folder/data", true);
        paths.add("Folder/data/child.txt", false);
        try {
            paths.add("Folder/data", false);
            fail("A file cannot replace a directory tree.");
        } catch (IOException expected) { }
    }

    @Test public void rejectsUnsafeAndEmptySegments() throws Exception {
        PortableArchivePathRegistry paths = new PortableArchivePathRegistry();
        try {
            paths.add("Folder/../escape", false);
            fail("Traversal must be rejected.");
        } catch (IOException expected) { }
        try {
            paths.add("Folder//empty", false);
            fail("Empty path segments must be rejected.");
        } catch (IOException expected) { }
    }
}
