package com.creep33.burpcem.github;

import com.creep33.burpcem.model.AssetInfo;
import com.creep33.burpcem.model.ReleaseInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssetSelectorTest {

    private static ReleaseInfo release(String... assetNames) {
        List<AssetInfo> assets = java.util.Arrays.stream(assetNames)
                .map(name -> new AssetInfo(name, "https://github.com/o/r/releases/download/v1/" + name, 100))
                .toList();
        return new ReleaseInfo("v1.2.3", "Release", "2026-01-01T00:00:00Z", false, false,
                "https://github.com/o/r/releases/tag/v1.2.3", assets);
    }

    @Test
    void aSingleJarIsChosenWithoutAsking() throws Exception {
        AssetInfo asset = AssetSelector.select(release("my-ext-1.2.3.jar"), null);
        assertEquals("my-ext-1.2.3.jar", asset.name());
    }

    @Test
    void sourcesAndJavadocJarsAreNotCandidates() throws Exception {
        AssetInfo asset = AssetSelector.select(
                release("my-ext-1.2.3.jar", "my-ext-1.2.3-sources.jar", "my-ext-1.2.3-javadoc.jar"), null);
        assertEquals("my-ext-1.2.3.jar", asset.name());
    }

    @Test
    void nonJarAssetsAreIgnored() {
        assertEquals(1, AssetSelector.candidates(
                release("ext.jar", "checksums.txt", "release-notes.md", "ext.zip")).size());
    }

    @Test
    void aReleaseWithoutJarsIsAnError() {
        GitHubException error = assertThrows(GitHubException.class,
                () -> AssetSelector.select(release("notes.txt"), null));
        assertTrue(error.getMessage().contains("no .jar asset"));
    }

    @Test
    void severalCandidatesRequireTheUserToChoose() {
        AssetSelector.AmbiguousAssetException error = assertThrows(AssetSelector.AmbiguousAssetException.class,
                () -> AssetSelector.select(release("ext-slim.jar", "ext-all.jar"), null));
        assertEquals(2, error.candidates().size());
    }

    @Test
    void aStoredPatternResolvesTheAmbiguity() throws Exception {
        AssetInfo asset = AssetSelector.select(
                release("ext-slim.jar", "ext-all.jar"), AssetSelector.patternForExactName("ext-all.jar"));
        assertEquals("ext-all.jar", asset.name());
    }

    @Test
    void aPatternThatNoLongerMatchesFailsLoudlyInsteadOfGuessing() {
        GitHubException error = assertThrows(GitHubException.class,
                () -> AssetSelector.select(release("ext-slim.jar", "ext-all.jar"), "\\Qgone\\.jar\\E"));
        assertTrue(error.getMessage().contains("match the stored pattern"));
    }

    @Test
    void anInvalidStoredPatternIsReportedClearly() {
        GitHubException error = assertThrows(GitHubException.class,
                () -> AssetSelector.select(release("ext.jar", "ext2.jar"), "[unclosed"));
        assertTrue(error.getMessage().contains("not a valid regular expression"));
    }

    @Test
    void theGeneralizedPatternFollowsTheSameAssetAcrossVersions() throws Exception {
        String pattern = AssetSelector.generalizeVersion("my-ext-1.2.3-all.jar");

        AssetInfo next = AssetSelector.select(release("my-ext-2.0.0-all.jar", "my-ext-2.0.0-slim.jar"), pattern);
        assertEquals("my-ext-2.0.0-all.jar", next.name());
    }

    @Test
    void anAssetNameWithoutDigitsGeneralizesToItself() throws Exception {
        String pattern = AssetSelector.generalizeVersion("extension.jar");
        assertEquals("extension.jar", AssetSelector.select(release("extension.jar", "other.jar"), pattern).name());
    }
}
