package com.creep33.burpcem.burp;

import com.creep33.burpcem.util.BuildInfo;
import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;

/**
 * Rate limiter and circuit breaker around configuration imports.
 *
 * <p>Importing an extension list makes Burp reload every extension in it,
 * including this one. That means an import is effectively a self-restart: if
 * anything makes the freshly loaded instance import again, the result is an
 * unbounded loop that grows Burp's extension list on every pass. This has
 * happened; see {@code dev/spike-notes.md}.</p>
 *
 * <p>State lives on disk rather than in memory precisely because the in-memory
 * copy does not survive the reload that an import triggers.</p>
 */
public final class ImportGuard {

    /**
     * An import within this window of the previous one is refused outright.
     *
     * <p>Tuned to block repetition at machine speed without getting in a
     * person's way: the runaway loop fired roughly every 2.5 seconds, whereas a
     * user installing and uninstalling deliberately will not manage two changes
     * in five.</p>
     */
    static final Duration COOLDOWN = Duration.ofSeconds(5);

    /**
     * Ceiling on imports inside {@link #WINDOW}, whatever the reason. Set high
     * enough that ordinary use never reaches it, low enough that a loop trips it
     * within a couple of minutes.
     */
    static final int MAX_IMPORTS_PER_WINDOW = 20;
    static final Duration WINDOW = Duration.ofMinutes(5);

    /** Why an import was refused, or {@link #ALLOWED}. */
    public enum Decision {
        ALLOWED,
        COOLDOWN_ACTIVE,
        WINDOW_EXHAUSTED,
        TRIPPED
    }

    private final Path file;
    private final Log log;
    private final String version;

    private Instant lastImportAt = Instant.EPOCH;
    private Instant windowStartedAt = Instant.EPOCH;
    private int importsInWindow;
    private boolean tripped;
    private String trippedReason;
    private String trippedByVersion;

    public ImportGuard(Path file, Log log) {
        this(file, log, BuildInfo.version());
    }

    ImportGuard(Path file, Log log, String version) {
        this.file = file;
        this.log = log;
        this.version = version;
        load();
        clearIfTrippedByAnOlderBuild();
    }

    /**
     * A breaker tripped by a previous build was tripped by that build's bugs.
     * Holding it against a version that has since been fixed would leave the
     * extension permanently and silently inert, which is its own failure mode.
     * The trip is cleared, loudly, and the new build gets one chance to prove
     * itself — the post-write verification is still there to catch it.
     */
    private void clearIfTrippedByAnOlderBuild() {
        if (!tripped || version.equals(trippedByVersion)) {
            return;
        }
        log.warn("Changes to Burp's extension list were blocked by version "
                + (trippedByVersion == null ? "an earlier build" : trippedByVersion)
                + " (\"" + trippedReason + "\"). This is version " + version
                + ", so the block has been lifted. Every change is still verified and rolled back "
                + "if the result is wrong.");
        tripped = false;
        trippedReason = null;
        trippedByVersion = null;
        save();
    }

    public synchronized Decision check() {
        return check(Instant.now());
    }

    synchronized Decision check(Instant now) {
        if (tripped) {
            return Decision.TRIPPED;
        }
        if (Duration.between(lastImportAt, now).compareTo(COOLDOWN) < 0) {
            return Decision.COOLDOWN_ACTIVE;
        }
        if (Duration.between(windowStartedAt, now).compareTo(WINDOW) < 0
                && importsInWindow >= MAX_IMPORTS_PER_WINDOW) {
            return Decision.WINDOW_EXHAUSTED;
        }
        return Decision.ALLOWED;
    }

    public synchronized void recordImport() {
        recordImport(Instant.now());
    }

    synchronized void recordImport(Instant now) {
        if (Duration.between(windowStartedAt, now).compareTo(WINDOW) >= 0) {
            windowStartedAt = now;
            importsInWindow = 0;
        }
        importsInWindow++;
        lastImportAt = now;
        save();
    }

    /**
     * Permanently refuses further imports until the user clears it. Called when
     * a post-import check finds Burp did something other than what was asked.
     */
    public synchronized void trip(String reason) {
        tripped = true;
        trippedReason = reason;
        trippedByVersion = version;
        save();
        log.error("Refusing any further changes to Burp's extension list: " + reason
                + ". Clear this from the Community Extensions tab once you have checked "
                + "Settings > Extensions.", null);
    }

    public synchronized boolean isTripped() {
        return tripped;
    }

    public synchronized String trippedReason() {
        return trippedReason;
    }

    public synchronized void reset() {
        tripped = false;
        trippedReason = null;
        trippedByVersion = null;
        importsInWindow = 0;
        windowStartedAt = Instant.EPOCH;
        lastImportAt = Instant.EPOCH;
        save();
        log.warn("Import guard cleared by the user.");
    }

    public String explain(Decision decision) {
        switch (decision) {
            case COOLDOWN_ACTIVE:
                return "Burp's extension list was changed less than " + COOLDOWN.toSeconds()
                        + " seconds ago. Importing again this soon is how a reload loop starts, so it is refused. "
                        + "Try again in a moment.";
            case WINDOW_EXHAUSTED:
                return "Burp's extension list has already been changed " + MAX_IMPORTS_PER_WINDOW
                        + " times in the last " + WINDOW.toMinutes() + " minutes. Refusing more until that "
                        + "settles, in case something is looping.";
            case TRIPPED:
                return "Changes to Burp's extension list are disabled: " + trippedReason
                        + " Check Settings > Extensions, then clear the block from the Community Extensions tab.";
            default:
                return "";
        }
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            JsonObject state = Json.parse(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            lastImportAt = Instant.ofEpochMilli(Json.optLong(state, "lastImportAt", 0));
            windowStartedAt = Instant.ofEpochMilli(Json.optLong(state, "windowStartedAt", 0));
            importsInWindow = (int) Json.optLong(state, "importsInWindow", 0);
            tripped = Json.optBoolean(state, "tripped", false);
            trippedReason = Json.optString(state, "trippedReason", null);
            trippedByVersion = Json.optString(state, "trippedByVersion", null);
        } catch (IOException | RuntimeException e) {
            log.warn("Ignoring unreadable import guard state: " + e.getMessage());
        }
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            JsonObject state = new JsonObject();
            state.addProperty("lastImportAt", lastImportAt.toEpochMilli());
            state.addProperty("windowStartedAt", windowStartedAt.toEpochMilli());
            state.addProperty("importsInWindow", importsInWindow);
            state.addProperty("tripped", tripped);
            state.addProperty("trippedReason", trippedReason);
            state.addProperty("trippedByVersion", trippedByVersion);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, Json.gson().toJson(state), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            // If this cannot be persisted the guard is weaker than intended, and
            // the user needs to know rather than find out through a loop.
            log.error("Could not persist the import guard state to " + file
                    + ". The loop protection is degraded.", e);
        }
    }
}
