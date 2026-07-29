package com.creep33.burpcem.burp;

import burp.api.montoya.MontoyaApi;
import burp.api.montoya.persistence.Preferences;

import com.creep33.burpcem.store.PreferenceStore;

/**
 * {@link PreferenceStore} backed by Burp's user-level preferences, which live in
 * the Burp user configuration file.
 */
public final class BurpPreferenceStore implements PreferenceStore {

    private final Preferences preferences;

    public BurpPreferenceStore(MontoyaApi api) {
        this.preferences = api.persistence().preferences();
    }

    @Override
    public String getString(String key) {
        return preferences.getString(key);
    }

    @Override
    public void setString(String key, String value) {
        preferences.setString(key, value);
    }

    @Override
    public void delete(String key) {
        preferences.deleteString(key);
    }
}
