package com.creep33.burpcem.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RepoRefTest {

    @Test
    void acceptsTheShorthandForm() {
        RepoRef ref = RepoRef.parse("PortSwigger/example-extension");
        assertEquals("PortSwigger", ref.owner());
        assertEquals("example-extension", ref.repo());
        assertEquals("PortSwigger__example-extension", ref.id());
    }

    @Test
    void acceptsBrowserAndCloneUrls() {
        assertEquals("o/r", RepoRef.parse("https://github.com/o/r").slug());
        assertEquals("o/r", RepoRef.parse("https://github.com/o/r.git").slug());
        assertEquals("o/r", RepoRef.parse("https://github.com/o/r/tree/main/src").slug());
        assertEquals("o/r", RepoRef.parse("github.com/o/r").slug());
        assertEquals("o/r", RepoRef.parse("git@github.com:o/r.git").slug());
        assertEquals("o/r", RepoRef.parse("  https://github.com/o/r/  ").slug());
    }

    @Test
    void rejectsInputThatIsNotARepository() {
        assertThrows(IllegalArgumentException.class, () -> RepoRef.parse(""));
        assertThrows(IllegalArgumentException.class, () -> RepoRef.parse("not a repo"));
        assertThrows(IllegalArgumentException.class, () -> RepoRef.parse("https://gitlab.com/o/r"));
    }

    @Test
    void rejectsPathTraversalDisguisedAsARepoName() {
        assertThrows(IllegalArgumentException.class, () -> RepoRef.parse("../.."));
        assertThrows(IllegalArgumentException.class, () -> RepoRef.parse("o/.."));
    }
}
