package com.creep33.burpcem.install;

import com.creep33.burpcem.model.InstalledExtension;
import com.creep33.burpcem.model.UpdateStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateCheckerReportingTest {

    private static InstalledExtension named(String name) {
        InstalledExtension extension = new InstalledExtension();
        extension.setId("owner__" + name);
        extension.setOwner("owner");
        extension.setRepo(name);
        extension.setDisplayName(name);
        return extension;
    }

    private static UpdateChecker.Result result(String name, UpdateStatus status) {
        return new UpdateChecker.Result(named(name), status, "v1", null, null);
    }

    @Test
    void extensionsThatCouldNotBeCheckedAreListedSeparately() {
        List<UpdateChecker.Result> results = List.of(
                result("checked", UpdateStatus.OK),
                result("skippedOne", UpdateStatus.RATE_LIMITED),
                result("skippedTwo", UpdateStatus.RATE_LIMITED),
                result("broken", UpdateStatus.ERROR));

        assertEquals(List.of("skippedOne", "skippedTwo"), UpdateChecker.rateLimited(results));
    }

    @Test
    void nothingIsReportedAsSkippedWhenTheSweepCompleted() {
        assertTrue(UpdateChecker.rateLimited(List.of(
                result("a", UpdateStatus.OK),
                result("b", UpdateStatus.UPDATE_AVAILABLE))).isEmpty());
    }

    @Test
    void aRateLimitedResultIsNotAnUpdateAndNotUpToDate() {
        UpdateChecker.Result skipped = result("a", UpdateStatus.RATE_LIMITED);

        assertFalse(skipped.hasUpdate());
        assertFalse(skipped.status() == UpdateStatus.OK,
                "an unchecked extension must never be reported as up to date");
    }

    @Test
    void theStatusLabelSaysWhyItWasNotChecked() {
        assertTrue(UpdateStatus.RATE_LIMITED.label().toLowerCase().contains("not checked"));
        assertTrue(UpdateStatus.RATE_LIMITED.label().toLowerCase().contains("rate limit"));
    }
}
