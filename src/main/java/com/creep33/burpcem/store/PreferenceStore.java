package com.creep33.burpcem.store;

import java.util.HashMap;
import java.util.Map;

/**
 * Minimal key/value persistence. Backed by Burp's user preferences at runtime,
 * by a map in tests.
 */
public interface PreferenceStore {

    String getString(String key);

    void setString(String key, String value);

    void delete(String key);

    /** In-memory implementation for tests and for running outside Burp. */
    static PreferenceStore inMemory() {
        Map<String, String> values = new HashMap<>();
        return new PreferenceStore() {
            @Override
            public String getString(String key) {
                return values.get(key);
            }

            @Override
            public void setString(String key, String value) {
                values.put(key, value);
            }

            @Override
            public void delete(String key) {
                values.remove(key);
            }
        };
    }
}
