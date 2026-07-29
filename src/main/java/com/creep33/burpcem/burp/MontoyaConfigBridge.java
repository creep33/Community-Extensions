package com.creep33.burpcem.burp;

import burp.api.montoya.MontoyaApi;

/** {@link ConfigBridge} backed by the real Montoya API. */
public final class MontoyaConfigBridge implements ConfigBridge {

    private final MontoyaApi api;

    public MontoyaConfigBridge(MontoyaApi api) {
        this.api = api;
    }

    @Override
    public String exportUserOptions(String path) {
        return api.burpSuite().exportUserOptionsAsJson(path);
    }

    @Override
    public void importUserOptions(String json) {
        api.burpSuite().importUserOptionsFromJson(json);
    }
}
