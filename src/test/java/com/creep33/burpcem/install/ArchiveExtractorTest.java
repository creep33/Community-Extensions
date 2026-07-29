package com.creep33.burpcem.install;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveExtractorTest {

    @TempDir
    Path tempDir;

    /** Builds a zip shaped like GitHub's, wrapped in a {@code repo-sha/} directory. */
    private Path zipOf(Map<String, String> entries) throws IOException {
        Path zip = tempDir.resolve("source-" + entries.hashCode() + ".zip");
        try (OutputStream out = Files.newOutputStream(zip);
             ZipOutputStream zout = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zout.putNextEntry(new ZipEntry(entry.getKey()));
                if (entry.getValue() != null) {
                    zout.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                }
                zout.closeEntry();
            }
        }
        return zip;
    }

    @Test
    void theRepositoryTreeIsExtractedWithItsLayoutIntact() throws IOException {
        // Exactly the shape that broke Autorize: an entry point plus a package
        // it imports from. Downloading only the entry point cannot work.
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("Autorize-abc1234/", null);
        entries.put("Autorize-abc1234/Autorize.py", "from authorization.authorization import handle_message");
        entries.put("Autorize-abc1234/authorization/", null);
        entries.put("Autorize-abc1234/authorization/__init__.py", "");
        entries.put("Autorize-abc1234/authorization/authorization.py", "def handle_message(): pass");

        Path destination = tempDir.resolve("out");
        int files = ArchiveExtractor.extract(zipOf(entries), destination, 1024 * 1024);

        assertEquals(3, files);
        assertTrue(Files.isRegularFile(destination.resolve("Autorize.py")));
        assertTrue(Files.isRegularFile(destination.resolve("authorization/authorization.py")),
                "the sibling package the entry point imports must be there");
        assertFalse(Files.exists(destination.resolve("Autorize-abc1234")),
                "GitHub's wrapper directory must be stripped");
    }

    @Test
    void anEntryEscapingTheDestinationIsRefused() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("repo-abc/../../evil.py", "pwned");

        Path destination = tempDir.resolve("out");
        IOException error = assertThrows(IOException.class,
                () -> ArchiveExtractor.extract(zipOf(entries), destination, 1024 * 1024));

        assertTrue(error.getMessage().contains("outside the install directory"));
        assertFalse(Files.exists(tempDir.resolve("evil.py")));
        assertFalse(Files.exists(tempDir.getParent().resolve("evil.py")));
    }

    @Test
    void anArchiveBiggerThanTheLimitIsRefused() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("repo-abc/big.py", "x".repeat(5000));

        assertThrows(IOException.class,
                () -> ArchiveExtractor.extract(zipOf(entries), tempDir.resolve("out"), 1000));
    }

    @Test
    void anArchiveWithNoFilesIsRefused() throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("repo-abc/", null);

        assertThrows(IOException.class,
                () -> ArchiveExtractor.extract(zipOf(entries), tempDir.resolve("out"), 1024));
    }

    @Test
    void theWrapperDirectoryIsStrippedFromEveryPathShape() {
        assertEquals("Autorize.py", ArchiveExtractor.stripLeadingDirectory("Autorize-abc/Autorize.py"));
        assertEquals("a/b/c.py", ArchiveExtractor.stripLeadingDirectory("repo-sha/a/b/c.py"));
        assertEquals("a/b.py", ArchiveExtractor.stripLeadingDirectory("repo-sha\\a\\b.py"));
        assertEquals("", ArchiveExtractor.stripLeadingDirectory("loose-file-at-root.py"));
    }
}
