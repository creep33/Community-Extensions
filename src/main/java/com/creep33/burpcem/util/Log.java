package com.creep33.burpcem.util;

/**
 * Logging abstraction so that everything below the Burp integration layer can be
 * unit tested without a running Burp.
 */
public interface Log {

    void info(String message);

    void warn(String message);

    void error(String message, Throwable cause);

    /** Discards everything. Useful in tests. */
    static Log noop() {
        return new Log() {
            @Override
            public void info(String message) {
            }

            @Override
            public void warn(String message) {
            }

            @Override
            public void error(String message, Throwable cause) {
            }
        };
    }
}
