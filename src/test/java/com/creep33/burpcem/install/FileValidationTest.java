package com.creep33.burpcem.install;

import com.creep33.burpcem.model.ExtensionType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileValidationTest {

    @TempDir
    Path tempDir;

    private Path write(String name, byte[] content) throws IOException {
        Path file = tempDir.resolve(name);
        Files.write(file, content);
        return file;
    }

    @Test
    void aRealJarPasses() throws IOException {
        Path jar = write("ext.jar", new byte[]{0x50, 0x4B, 0x03, 0x04, 0x00, 0x00});
        assertDoesNotThrow(() -> FileValidation.verify(jar, ExtensionType.JAVA));
    }

    @Test
    void anHtmlErrorPageServedInsteadOfAJarIsRejected() throws IOException {
        Path jar = write("ext.jar", "<!DOCTYPE html><html>Not Found".getBytes(StandardCharsets.UTF_8));
        IOException error = assertThrows(IOException.class, () -> FileValidation.verify(jar, ExtensionType.JAVA));
        assertTrue(error.getMessage().contains("not a jar"));
    }

    @Test
    void anEmptyDownloadIsRejected() throws IOException {
        Path jar = write("ext.jar", new byte[0]);
        assertThrows(IOException.class, () -> FileValidation.verify(jar, ExtensionType.JAVA));
    }

    @Test
    void aPythonScriptPasses() throws IOException {
        Path script = write("ext.py", "from burp import IBurpExtender\n".getBytes(StandardCharsets.UTF_8));
        assertDoesNotThrow(() -> FileValidation.verify(script, ExtensionType.PYTHON));
    }

    @Test
    void anArchiveMasqueradingAsAScriptIsRejected() throws IOException {
        Path script = write("ext.py", new byte[]{0x50, 0x4B, 0x03, 0x04, 0x01});
        assertThrows(IOException.class, () -> FileValidation.verify(script, ExtensionType.PYTHON));
    }

    @Test
    void binaryContentIsRejectedForScripts() throws IOException {
        Path script = write("ext.rb", new byte[]{0x23, 0x21, 0x00, 0x01, 0x02});
        assertThrows(IOException.class, () -> FileValidation.verify(script, ExtensionType.RUBY));
    }

    @Test
    void anAssetNameCannotEscapeItsVersionDirectory() {
        assertEquals("evil.jar", Installer.sanitizeFileName("../../evil.jar"));
        assertEquals("evil.jar", Installer.sanitizeFileName("..\\..\\evil.jar"));
        assertEquals("extension.jar", Installer.sanitizeFileName(".."));
        assertEquals("extension.jar", Installer.sanitizeFileName(""));
    }
}
