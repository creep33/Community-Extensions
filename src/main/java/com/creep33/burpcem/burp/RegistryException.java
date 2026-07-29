package com.creep33.burpcem.burp;

/** Raised when the Burp extension list could not be read or rewritten safely. */
public class RegistryException extends Exception {

    public RegistryException(String message) {
        super(message);
    }

    public RegistryException(String message, Throwable cause) {
        super(message, cause);
    }
}
