package com.creep33.burpcem.github;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "0/60 calls left" on its own leaves the user unable to tell whether the action
 * ran and spent the last call, or never ran at all. These pin down that the
 * message says which.
 */
class RateLimitReportingTest {

    private static RateLimitInfo exhausted() {
        return new RateLimitInfo(60, 0, Instant.now().plusSeconds(1800).getEpochSecond());
    }

    @Test
    void theBlockedMessageNamesWhatDidNotHappen() {
        String message = exhausted().blockedMessage("2 extension(s) were not updated: A, B");

        assertTrue(message.startsWith("2 extension(s) were not updated: A, B"),
                "the failure comes first, not the numbers");
        assertTrue(message.contains("0/60"));
        assertTrue(message.contains("resets at"));
    }

    @Test
    void theBlockedMessageSaysHowToRaiseTheLimit() {
        String message = exhausted().blockedMessage("Could not check for updates.");

        assertTrue(message.contains("60 calls an hour"));
        assertTrue(message.contains("token"), "the way out has to be in the same message");
    }

    @Test
    void anUnknownLimitStillProducesAUsableMessage() {
        String message = RateLimitInfo.unknown().blockedMessage("Could not look up owner/repo.");

        assertTrue(message.startsWith("Could not look up owner/repo."));
        assertFalse(message.contains("-1"), "an unknown count must not leak as a number");
    }

    @Test
    void anExhaustedLimitIsRecognisedOnTheException() {
        GitHubException error = new GitHubException("rate limited", null, exhausted());

        assertTrue(error.isRateLimited());
    }

    @Test
    void anOrdinaryFailureIsNotMistakenForARateLimit() {
        assertFalse(new GitHubException("not found").isRateLimited());
        assertFalse(new GitHubException("boom", null, new RateLimitInfo(60, 42, 0)).isRateLimited());
        assertFalse(new GitHubException("boom", null, RateLimitInfo.unknown()).isRateLimited());
    }

    @Test
    void lowIsNotTheSameAsExhausted() {
        RateLimitInfo low = new RateLimitInfo(60, 3, 0);

        assertTrue(low.isLow());
        assertFalse(low.isExhausted(), "stopping early is not the same as having failed");
    }
}
