package com.creep33.burpcem.github;

/** Any failure talking to GitHub, already reduced to a user-readable message. */
public class GitHubException extends Exception {

    private final RateLimitInfo rateLimit;

    public GitHubException(String message) {
        this(message, null, null);
    }

    public GitHubException(String message, Throwable cause) {
        this(message, cause, null);
    }

    public GitHubException(String message, Throwable cause, RateLimitInfo rateLimit) {
        super(message, cause);
        this.rateLimit = rateLimit;
    }

    /** Rate limit state at the time of the failure, when known. */
    public RateLimitInfo rateLimit() {
        return rateLimit;
    }

    /** True when this failed only because GitHub's rate limit was used up. */
    public boolean isRateLimited() {
        return rateLimit != null && rateLimit.isExhausted();
    }
}
