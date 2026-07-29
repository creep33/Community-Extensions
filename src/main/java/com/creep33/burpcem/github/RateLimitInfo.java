package com.creep33.burpcem.github;

import java.net.http.HttpHeaders;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Snapshot of the {@code X-RateLimit-*} headers from the last API response. */
public final class RateLimitInfo {

    /** Below this many remaining calls the update sweep stops early. */
    public static final int LOW_WATER_MARK = 5;

    private static final DateTimeFormatter LOCAL_TIME =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());

    private final int limit;
    private final int remaining;
    private final long resetEpochSeconds;

    public RateLimitInfo(int limit, int remaining, long resetEpochSeconds) {
        this.limit = limit;
        this.remaining = remaining;
        this.resetEpochSeconds = resetEpochSeconds;
    }

    public static RateLimitInfo unknown() {
        return new RateLimitInfo(-1, -1, 0);
    }

    public static RateLimitInfo from(HttpHeaders headers) {
        return new RateLimitInfo(
                parse(headers, "x-ratelimit-limit", -1),
                parse(headers, "x-ratelimit-remaining", -1),
                parse(headers, "x-ratelimit-reset", 0));
    }

    private static int parse(HttpHeaders headers, String name, int fallback) {
        return (int) headers.firstValue(name).map(value -> {
            try {
                return Long.parseLong(value.trim());
            } catch (NumberFormatException e) {
                return (long) fallback;
            }
        }).orElse((long) fallback).longValue();
    }

    public int limit() {
        return limit;
    }

    public int remaining() {
        return remaining;
    }

    public boolean isKnown() {
        return remaining >= 0;
    }

    public boolean isLow() {
        return isKnown() && remaining < LOW_WATER_MARK;
    }

    public boolean isExhausted() {
        return isKnown() && remaining == 0;
    }

    public String resetLocalTime() {
        if (resetEpochSeconds <= 0) {
            return "unknown";
        }
        return LOCAL_TIME.format(Instant.ofEpochSecond(resetEpochSeconds));
    }

    @Override
    public String toString() {
        if (!isKnown()) {
            return "rate limit unknown";
        }
        return remaining + "/" + limit + " GitHub API calls left, resets at " + resetLocalTime();
    }

    /**
     * The same figures, but stated as the reason something did not happen.
     *
     * <p>Reporting "0/60 calls left" on its own leaves the user guessing whether
     * the action ran and used the last call, or never ran at all. This says
     * which.</p>
     */
    public String blockedMessage(String whatFailed) {
        StringBuilder text = new StringBuilder(whatFailed);
        text.append('\n').append('\n');
        if (isKnown()) {
            text.append("GitHub's API rate limit is used up: ").append(remaining).append('/').append(limit)
                    .append(" calls left, resets at ").append(resetLocalTime()).append('.');
        } else {
            text.append("GitHub's API rate limit was reached.");
        }
        text.append("\n\nUnauthenticated access is 60 calls an hour per IP address. "
                + "Adding a personal access token in Settings raises it to 5000.");
        return text.toString();
    }
}
