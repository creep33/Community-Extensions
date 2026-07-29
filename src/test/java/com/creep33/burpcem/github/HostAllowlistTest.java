package com.creep33.burpcem.github;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostAllowlistTest {

    @Test
    void githubHostsOverHttpsAreAllowed() {
        assertTrue(HostAllowlist.isAllowed(URI.create("https://api.github.com/repos/a/b")));
        assertTrue(HostAllowlist.isAllowed(URI.create("https://github.com/a/b/releases")));
        assertTrue(HostAllowlist.isAllowed(URI.create("https://codeload.github.com/a/b/tar.gz/main")));
        assertTrue(HostAllowlist.isAllowed(URI.create("https://objects.githubusercontent.com/x")));
        assertTrue(HostAllowlist.isAllowed(URI.create("https://raw.githubusercontent.com/a/b/main/x.py")));
    }

    @Test
    void plainHttpIsRejectedEvenOnGitHub() {
        assertFalse(HostAllowlist.isAllowed(URI.create("http://api.github.com/repos/a/b")));
    }

    @Test
    void lookalikeHostsAreRejected() {
        assertFalse(HostAllowlist.isAllowed(URI.create("https://github.com.evil.test/a/b")));
        assertFalse(HostAllowlist.isAllowed(URI.create("https://notgithubusercontent.com/x")));
        assertFalse(HostAllowlist.isAllowed(URI.create("https://evil.test/githubusercontent.com")));
        assertFalse(HostAllowlist.isAllowed(URI.create("https://api.github.com.evil.test/x")));
    }

    @Test
    void credentialsOnlyGoToGitHubProper() {
        assertTrue(HostAllowlist.acceptsCredentials(URI.create("https://api.github.com/repos/a/b")));
        assertTrue(HostAllowlist.acceptsCredentials(URI.create("https://github.com/a/b")));
        assertFalse(HostAllowlist.acceptsCredentials(URI.create("https://objects.githubusercontent.com/x")),
                "the token must not follow an asset redirect to storage");
        assertFalse(HostAllowlist.acceptsCredentials(URI.create("https://raw.githubusercontent.com/x")));
    }

    @Test
    void requireAllowedThrowsForADisallowedTarget() {
        assertThrows(GitHubException.class,
                () -> HostAllowlist.requireAllowed(URI.create("https://evil.test/payload.jar")));
    }
}
