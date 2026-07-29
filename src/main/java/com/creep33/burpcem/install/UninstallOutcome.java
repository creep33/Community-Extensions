package com.creep33.burpcem.install;

/** Result of an uninstall attempt. */
public final class UninstallOutcome {

    private final boolean completed;
    private final String message;

    private UninstallOutcome(boolean completed, String message) {
        this.completed = completed;
        this.message = message;
    }

    public static UninstallOutcome done(String message) {
        return new UninstallOutcome(true, message);
    }

    /** Nothing was deleted, because Burp's entry could not be removed first. */
    public static UninstallOutcome aborted(String message) {
        return new UninstallOutcome(false, message);
    }

    /** False when the files are still on disk and the extension still installed. */
    public boolean completed() {
        return completed;
    }

    public String message() {
        return message;
    }
}
