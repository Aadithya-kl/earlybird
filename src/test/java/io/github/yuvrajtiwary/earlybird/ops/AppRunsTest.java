package io.github.yuvrajtiwary.earlybird.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.yuvrajtiwary.earlybird.common.AdminAlerts;
import io.github.yuvrajtiwary.earlybird.persistence.AppRunRepository;
import io.github.yuvrajtiwary.earlybird.persistence.AppRunRepository.AppRun;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Issue #54: a run that never shut down cleanly is reported once the new run has settled. */
class AppRunsTest {

    private static final Instant NOW = Instant.parse("2026-11-30T03:00:00Z");
    private final AppRunRepository runs = mock(AppRunRepository.class);
    private final AdminAlerts admin = mock(AdminAlerts.class);
    private final AppRuns appRuns = new AppRuns(runs, admin, Clock.fixed(NOW, ZoneOffset.UTC), "1.2.0", "abc1234",
            Duration.ofHours(1)); // the delayed check never fires during the test; it's called directly

    @Test
    void aPreviousRunThatNeverStoppedIsReported() {
        when(runs.previous(9)).thenReturn(Optional.of(new AppRun(8, Instant.parse("2026-11-29T19:50:00Z"), null)));
        when(runs.endedWithoutShutdown(NOW.minus(Duration.ofDays(1)), 9)).thenReturn(2);

        appRuns.checkPrevious(9);

        ArgumentCaptor<String> html = ArgumentCaptor.forClass(String.class);
        verify(admin).notifyOncePerDay(eq("unexpected-stop"), html.capture());
        assertThat(html.getValue()).contains("unexpected stop", "30 Nov, 01:20 IST", "2 times");
    }

    @Test
    void aCleanStopOrNoPreviousRunIsQuiet() {
        when(runs.previous(9)).thenReturn(Optional.of(new AppRun(8, NOW.minusSeconds(3600), NOW.minusSeconds(60))));
        appRuns.checkPrevious(9);
        when(runs.previous(1)).thenReturn(Optional.empty());
        appRuns.checkPrevious(1);

        verify(admin, never()).notifyOncePerDay(anyString(), anyString());
    }

    @Test
    void aGracefulShutdownMarksTheCurrentRunStopped() {
        when(runs.start(NOW, "1.2.0", "abc1234")).thenReturn(42L);

        appRuns.started();
        appRuns.stopped();

        verify(runs).stop(42L, NOW);
    }

    @Test
    void aShutdownBeforeStartingRecordsNothing() {
        appRuns.stopped();

        verify(runs, never()).stop(anyLong(), org.mockito.ArgumentMatchers.any());
    }
}
