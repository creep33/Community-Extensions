package com.creep33.burpcem.install;

import com.creep33.burpcem.model.ExtensionType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sanity checks on a downloaded file before it is handed to Burp.
 *
 * <p>This is not a security boundary — a malicious jar is still a valid jar.
 * It catches the common failure of downloading an HTML error page, a login
 * redirect, or the wrong asset entirely.</p>
 */
public final class FileValidation {

    private static final byte[] ZIP_MAGIC = {0x50, 0x4B, 0x03, 0x04};
    private static final byte[] ZIP_EMPTY_MAGIC = {0x50, 0x4B, 0x05, 0x06};
    private static final int SNIFF_BYTES = 8192;

    private FileValidation() {
    }

    public static void verify(Path file, ExtensionType type) throws IOException {
        byte[] head = readHead(file);
        if (head.length == 0) {
            throw new IOException("Downloaded file is empty");
        }
        switch (type) {
            case JAVA:
                if (!startsWith(head, ZIP_MAGIC) && !startsWith(head, ZIP_EMPTY_MAGIC)) {
                    throw new IOException("Downloaded file is not a jar archive (bad magic bytes). "
                            + "The release asset may be an installer, a checksum file, or an error page.");
                }
                break;
            case PYTHON:
            case RUBY:
                if (startsWith(head, ZIP_MAGIC) || startsWith(head, ZIP_EMPTY_MAGIC)) {
                    throw new IOException("Expected a text script but downloaded an archive");
                }
                if (looksBinary(head)) {
                    throw new IOException("Expected a text script but the downloaded file is binary");
                }
                break;
            default:
                throw new IOException("Unsupported extension type: " + type);
        }
    }

    private static byte[] readHead(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(SNIFF_BYTES);
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** A NUL byte in the first few KB means this is not source code. */
    private static boolean looksBinary(byte[] head) {
        for (byte b : head) {
            if (b == 0) {
                return true;
            }
        }
        return false;
    }
}
