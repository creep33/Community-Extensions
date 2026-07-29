package com.creep33.burpcem.github;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

/**
 * Every URL this extension fetches — including each hop of a redirect chain —
 * must resolve to one of these hosts over HTTPS. A release download that tries
 * to bounce somewhere else is refused rather than followed.
 */
public final class HostAllowlist {

    private static final Set<String> EXACT = Set.of(
            "api.github.com",
            "github.com",
            "www.github.com",
            "codeload.github.com");

    private static final String SUFFIX = ".githubusercontent.com";

    private HostAllowlist() {
    }

    public static boolean isAllowed(URI uri) {
        if (uri == null || uri.getHost() == null) {
            return false;
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return EXACT.contains(host) || host.endsWith(SUFFIX);
    }

    /**
     * The credential is only ever attached to GitHub's own API and web hosts.
     * Asset downloads are redirected to storage hosts, and sending the token
     * there would hand it to a service that does not need it.
     */
    public static boolean acceptsCredentials(URI uri) {
        if (uri == null || uri.getHost() == null) {
            return false;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        return host.equals("api.github.com") || host.equals("github.com") || host.equals("www.github.com");
    }

    public static void requireAllowed(URI uri) throws GitHubException {
        if (!isAllowed(uri)) {
            throw new GitHubException("Refusing to fetch " + uri + " — not an allowed GitHub host over HTTPS");
        }
    }
}
