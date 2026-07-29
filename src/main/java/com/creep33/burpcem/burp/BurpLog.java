package com.creep33.burpcem.burp;

import burp.api.montoya.logging.Logging;

import com.creep33.burpcem.util.Log;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;

/**
 * Writes to Burp's extension output and to an on-disk audit log, so that what
 * was installed and when survives closing Burp.
 */
public final class BurpLog implements Log {

    private static final String PREFIX = "[Community Extensions] ";
    private static final long MAX_LOG_BYTES = 2L * 1024 * 1024;

    private final Logging logging;
    private final Path logFile;
    private final Consumer<String> uiSink;

    public BurpLog(Logging logging, Path logFile, Consumer<String> uiSink) {
        this.logging = logging;
        this.logFile = logFile;
        this.uiSink = uiSink;
    }

    @Override
    public void info(String message) {
        logging.logToOutput(PREFIX + message);
        record("INFO", message);
    }

    @Override
    public void warn(String message) {
        logging.logToOutput(PREFIX + "WARN: " + message);
        record("WARN", message);
    }

    @Override
    public void error(String message, Throwable cause) {
        StringBuilder text = new StringBuilder(message);
        if (cause != null) {
            StringWriter stack = new StringWriter();
            cause.printStackTrace(new PrintWriter(stack));
            text.append(System.lineSeparator()).append(stack);
        }
        logging.logToError(PREFIX + text);
        record("ERROR", text.toString());
    }

    private void record(String level, String message) {
        String line = DateTimeFormatter.ISO_INSTANT.format(Instant.now()) + " " + level + " " + message;
        if (uiSink != null) {
            uiSink.accept(line);
        }
        try {
            if (logFile == null) {
                return;
            }
            Files.createDirectories(logFile.getParent());
            rotateIfNeeded();
            Files.writeString(logFile, line + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            // The on-disk log is a convenience; never let it break an operation.
            logging.logToError(PREFIX + "Could not write to the audit log: " + e.getMessage());
        }
    }

    private void rotateIfNeeded() throws IOException {
        if (Files.exists(logFile) && Files.size(logFile) > MAX_LOG_BYTES) {
            Path rotated = logFile.resolveSibling(logFile.getFileName() + ".1");
            Files.deleteIfExists(rotated);
            Files.move(logFile, rotated);
        }
    }
}
