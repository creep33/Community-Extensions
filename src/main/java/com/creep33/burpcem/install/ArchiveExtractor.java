package com.creep33.burpcem.install;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Unpacks a GitHub source archive.
 *
 * <p>Script extensions are almost never a single file — a Python extension
 * typically imports sibling modules from its own directory — so the whole
 * repository tree is downloaded and extracted, preserving layout and file
 * names. Downloading just the entry point leaves it unable to import anything.</p>
 *
 * <p>The archive comes from a third party, so extraction is treated as hostile
 * input: entries that would escape the destination are refused, and both the
 * total size and the number of entries are capped.</p>
 */
public final class ArchiveExtractor {

    /** Ceiling on entries, to refuse an archive built to exhaust the disk. */
    private static final int MAX_ENTRIES = 20_000;

    private ArchiveExtractor() {
    }

    /**
     * Extracts {@code zip} into {@code destination}, stripping the single
     * top-level directory GitHub wraps its archives in.
     *
     * @param maxBytes ceiling on the total uncompressed size
     * @return the number of files written
     */
    public static int extract(Path zip, Path destination, long maxBytes) throws IOException {
        Files.createDirectories(destination);
        Path root = destination.toAbsolutePath().normalize();

        long written = 0;
        int files = 0;
        int entries = 0;

        try (InputStream in = Files.newInputStream(zip);
             ZipInputStream zin = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw new IOException("Archive contains more than " + MAX_ENTRIES + " entries");
                }

                String name = stripLeadingDirectory(entry.getName());
                if (name.isEmpty()) {
                    continue;
                }

                Path target = root.resolve(name).normalize();
                // Zip slip: an entry named ../../evil must not be written outside.
                if (!target.startsWith(root)) {
                    throw new IOException("Archive entry would be written outside the install directory: "
                            + entry.getName());
                }

                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }

                Files.createDirectories(target.getParent());
                long size = Files.copy(zin, target, StandardCopyOption.REPLACE_EXISTING);
                written += size;
                files++;
                if (written > maxBytes) {
                    throw new IOException("Archive expands to more than the configured limit of "
                            + maxBytes + " bytes");
                }
            }
        }

        if (files == 0) {
            throw new IOException("Archive contained no files");
        }
        return files;
    }

    /**
     * GitHub wraps source archives in a {@code <repo>-<sha>/} directory. Drop it
     * so paths match the repository as it is browsed.
     */
    static String stripLeadingDirectory(String entryName) {
        String normalised = entryName.replace('\\', '/');
        int slash = normalised.indexOf('/');
        if (slash < 0) {
            // A file at the archive root: nothing to strip, nothing to keep.
            return "";
        }
        return normalised.substring(slash + 1);
    }
}
