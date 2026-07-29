package com.creep33.burpcem.github;

import com.creep33.burpcem.model.AssetInfo;
import com.creep33.burpcem.model.ReleaseInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Picks the jar to install out of a release.
 *
 * <p>When a release ships more than one candidate the choice is made by the
 * user once and stored as a pattern in the manifest. Later updates reuse that
 * pattern; if it stops matching, the update fails loudly instead of guessing a
 * different file.</p>
 */
public final class AssetSelector {

    /** Suffixes that are never the extension itself. */
    private static final List<String> EXCLUDED_SUFFIXES = List.of(
            "-sources.jar", "-source.jar", "-javadoc.jar", "-doc.jar", "-tests.jar", "-test.jar");

    private AssetSelector() {
    }

    /** Candidate jars, in the order they appear in the release. */
    public static List<AssetInfo> candidates(ReleaseInfo release) {
        List<AssetInfo> result = new ArrayList<>();
        for (AssetInfo asset : release.assets()) {
            String name = asset.name().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".jar")) {
                continue;
            }
            boolean excluded = EXCLUDED_SUFFIXES.stream().anyMatch(name::endsWith);
            if (!excluded) {
                result.add(asset);
            }
        }
        return result;
    }

    /**
     * Resolves the asset to install.
     *
     * @param pattern the stored regular expression, or {@code null} on first install
     * @throws AmbiguousAssetException when the user has to choose
     * @throws GitHubException         when nothing usable is present
     */
    public static AssetInfo select(ReleaseInfo release, String pattern)
            throws GitHubException, AmbiguousAssetException {
        List<AssetInfo> candidates = candidates(release);
        if (candidates.isEmpty()) {
            throw new GitHubException("Release " + release.tagName()
                    + " has no .jar asset. If this extension is a Python or Ruby script, "
                    + "add it as a repository file instead.");
        }

        if (pattern != null && !pattern.isBlank()) {
            Pattern compiled = compile(pattern);
            List<AssetInfo> matching = candidates.stream()
                    .filter(asset -> compiled.matcher(asset.name()).matches())
                    .toList();
            if (matching.size() == 1) {
                return matching.get(0);
            }
            if (matching.isEmpty()) {
                throw new GitHubException("None of the assets in release " + release.tagName()
                        + " match the stored pattern '" + pattern + "'. Reinstall the extension to pick again.");
            }
            throw new AmbiguousAssetException(matching);
        }

        if (candidates.size() == 1) {
            return candidates.get(0);
        }
        throw new AmbiguousAssetException(candidates);
    }

    /** Escapes a concrete file name into a pattern that matches only that name. */
    public static String patternForExactName(String assetName) {
        return Pattern.quote(assetName);
    }

    /**
     * Turns a concrete asset name into a pattern that should still match the
     * equivalent asset in later releases, by loosening the version number:
     * {@code my-ext-1.2.3-all.jar} becomes {@code \Qmy-ext-\E\d+(?:\.\d+)*\Q-all.jar\E}.
     *
     * <p>This is a starting point, not a guarantee — the Add dialog shows the
     * result and lets the user edit it before anything is stored.</p>
     */
    public static String generalizeVersion(String assetName) {
        if (assetName == null || assetName.isBlank()) {
            return null;
        }
        java.util.regex.Matcher matcher = Pattern.compile("\\d+(?:\\.\\d+)+|\\d+").matcher(assetName);
        StringBuilder out = new StringBuilder();
        int last = 0;
        boolean replaced = false;
        while (matcher.find()) {
            appendLiteral(out, assetName.substring(last, matcher.start()));
            out.append("\\d+(?:\\.\\d+)*");
            last = matcher.end();
            replaced = true;
        }
        if (!replaced) {
            return Pattern.quote(assetName);
        }
        appendLiteral(out, assetName.substring(last));
        return out.toString();
    }

    private static void appendLiteral(StringBuilder out, String text) {
        if (!text.isEmpty()) {
            out.append(Pattern.quote(text));
        }
    }

    private static Pattern compile(String pattern) throws GitHubException {
        try {
            return Pattern.compile(pattern);
        } catch (PatternSyntaxException e) {
            throw new GitHubException("Stored asset pattern is not a valid regular expression: " + pattern, e);
        }
    }

    /** Raised when the user must decide which asset is the extension. */
    public static final class AmbiguousAssetException extends Exception {

        private final transient List<AssetInfo> candidates;

        public AmbiguousAssetException(List<AssetInfo> candidates) {
            super("Release contains " + candidates.size() + " candidate jars");
            this.candidates = List.copyOf(candidates);
        }

        public List<AssetInfo> candidates() {
            return candidates;
        }
    }
}
