package com.creep33.burpcem.github;

import com.creep33.burpcem.util.Json;
import com.creep33.burpcem.util.Log;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Conditional-request cache. Sending {@code If-None-Match} turns an unchanged
 * endpoint into a {@code 304} with an empty body, which saves the transfer and
 * the parse.
 *
 * <p>Measured against the live API in July 2026: a {@code 304} still decrements
 * {@code X-RateLimit-Remaining}, so this does <em>not</em> buy extra requests.
 * The rate limit is handled separately, by stopping the sweep early
 * ({@link RateLimitInfo#LOW_WATER_MARK}).</p>
 */
public final class EtagCache {

    private static final int MAX_ENTRIES = 300;
    private static final int MAX_BODY_CHARS = 512 * 1024;

    public static final class Entry {
        String etag;
        String body;

        Entry() {
        }

        Entry(String etag, String body) {
            this.etag = etag;
            this.body = body;
        }

        public String etag() {
            return etag;
        }

        public String body() {
            return body;
        }
    }

    private final Path file;
    private final Log log;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private boolean dirty;

    public EtagCache(Path file, Log log) {
        this.file = file;
        this.log = log;
        load();
    }

    public synchronized Entry get(String url) {
        return entries.get(url);
    }

    public synchronized void put(String url, String etag, String body) {
        if (etag == null || etag.isBlank() || body == null || body.length() > MAX_BODY_CHARS) {
            return;
        }
        // Re-insert so the least recently used entry stays at the head.
        entries.remove(url);
        entries.put(url, new Entry(etag, body));
        while (entries.size() > MAX_ENTRIES) {
            String oldest = entries.keySet().iterator().next();
            entries.remove(oldest);
        }
        dirty = true;
    }

    public synchronized void clear() {
        entries.clear();
        dirty = true;
    }

    public synchronized void flush() {
        if (!dirty) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            entries.forEach((url, entry) -> {
                JsonObject item = new JsonObject();
                item.addProperty("etag", entry.etag);
                item.addProperty("body", entry.body);
                root.add(url, item);
            });
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, Json.gson().toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            log.warn("Could not persist the ETag cache: " + e.getMessage());
        }
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            Type type = new TypeToken<LinkedHashMap<String, Entry>>() {
            }.getType();
            Map<String, Entry> loaded = Json.gson().fromJson(raw, type);
            if (loaded != null) {
                loaded.forEach((url, entry) -> {
                    if (entry != null && entry.etag != null && entry.body != null) {
                        entries.put(url, entry);
                    }
                });
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Ignoring unreadable ETag cache: " + e.getMessage());
        }
    }
}
