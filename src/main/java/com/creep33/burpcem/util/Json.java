package com.creep33.burpcem.util;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Shared Gson configuration. */
public final class Json {

    private static final Gson GSON = new GsonBuilder()
            .setPrettyPrinting()
            .serializeNulls()
            .disableHtmlEscaping()
            .create();

    private Json() {
    }

    public static Gson gson() {
        return GSON;
    }

    public static JsonElement parse(String raw) {
        return JsonParser.parseString(raw);
    }

    /**
     * Reads a nested object member, returning {@code null} when any step of the
     * path is missing or is not an object.
     */
    public static JsonElement path(JsonElement root, String... names) {
        JsonElement current = root;
        for (String name : names) {
            if (current == null || !current.isJsonObject()) {
                return null;
            }
            current = current.getAsJsonObject().get(name);
        }
        return current;
    }

    public static String optString(JsonObject object, String name, String fallback) {
        if (object == null) {
            return fallback;
        }
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        return element.getAsString();
    }

    public static boolean optBoolean(JsonObject object, String name, boolean fallback) {
        if (object == null) {
            return fallback;
        }
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        return element.getAsBoolean();
    }

    public static long optLong(JsonObject object, String name, long fallback) {
        if (object == null) {
            return fallback;
        }
        JsonElement element = object.get(name);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return element.getAsLong();
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
