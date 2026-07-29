package com.creep33.burpcem.model;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An {@code owner/repo} pair on github.com. */
public final class RepoRef {

    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._-]+");

    private static final Pattern[] URL_FORMS = {
            // https://github.com/owner/repo(.git)(/anything)
            Pattern.compile("^(?:https?://)?(?:www\\.)?github\\.com/([^/]+)/([^/?#]+?)(?:\\.git)?(?:[/?#].*)?$",
                    Pattern.CASE_INSENSITIVE),
            // git@github.com:owner/repo(.git)
            Pattern.compile("^git@github\\.com:([^/]+)/([^/?#]+?)(?:\\.git)?$", Pattern.CASE_INSENSITIVE),
            // owner/repo
            Pattern.compile("^([^/\\s]+)/([^/\\s]+?)(?:\\.git)?$")
    };

    private final String owner;
    private final String repo;

    private RepoRef(String owner, String repo) {
        this.owner = owner;
        this.repo = repo;
    }

    /**
     * Accepts {@code owner/repo}, a github.com URL, or an SSH clone URL.
     *
     * @throws IllegalArgumentException when the input is not a recognisable
     *                                  github.com repository reference
     */
    public static RepoRef parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Empty repository reference");
        }
        String trimmed = raw.trim();
        for (Pattern pattern : URL_FORMS) {
            Matcher matcher = pattern.matcher(trimmed);
            if (matcher.matches()) {
                String owner = matcher.group(1);
                String repo = matcher.group(2);
                if (isValidSegment(owner) && isValidSegment(repo)) {
                    return new RepoRef(owner, repo);
                }
            }
        }
        throw new IllegalArgumentException(
                "Not a GitHub repository reference: " + trimmed + " (expected owner/repo or a github.com URL)");
    }

    private static boolean isValidSegment(String value) {
        return value != null
                && !value.isEmpty()
                && !value.equals(".")
                && !value.equals("..")
                && SEGMENT.matcher(value).matches();
    }

    public String owner() {
        return owner;
    }

    public String repo() {
        return repo;
    }

    /** Stable, filesystem-safe identifier used for install directories. */
    public String id() {
        return owner + "__" + repo;
    }

    public String slug() {
        return owner + "/" + repo;
    }

    public String htmlUrl() {
        return "https://github.com/" + owner + "/" + repo;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof RepoRef)) {
            return false;
        }
        RepoRef that = (RepoRef) other;
        return owner.equalsIgnoreCase(that.owner) && repo.equalsIgnoreCase(that.repo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(owner.toLowerCase(Locale.ROOT), repo.toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return slug();
    }
}
