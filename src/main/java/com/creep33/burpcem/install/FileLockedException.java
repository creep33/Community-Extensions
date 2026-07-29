package com.creep33.burpcem.install;

import java.io.IOException;

/**
 * The extension file could not be replaced because something else has it open.
 *
 * <p>On Windows a jar that Burp has loaded cannot be overwritten. There is no
 * way around that from inside Burp, so the user is told to unload the extension
 * and try again rather than being handed a half-applied update.</p>
 */
public class FileLockedException extends IOException {

    public FileLockedException(String message, Throwable cause) {
        super(message, cause);
    }
}
