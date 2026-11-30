package io.github.yuvrajtiwary.earlybird.ops;

import io.github.yuvrajtiwary.earlybird.common.AdminAlerts;
import io.github.yuvrajtiwary.earlybird.persistence.AppRunRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

/**
 * Issue #54: which runs of the app ended without a clean shutdown. Each start is recorded and a graceful shutdown
 * marks it stopped. A few minutes after a start the previous run is checked: during a deploy the old instance is
 * still running when the new one starts, so only after {@code settle} does "not stopped" mean it died (out of memory,
 * killed). The admin then hears so on Telegram, at most once a day.
 */
class AppRuns {

    private static final Logger log = LoggerFactory.getLogger(AppRuns.class);
    static final Duration SETTLE = Duration.ofMinutes(5);
    private static final DateTimeFormatter IST = DateTimeFormatter.ofPattern("d MMM, HH:mm 'IST'", Locale.ENGLISH)
            .withZone(ZoneId.of("Asia/Kolkata"));

    private final AppRunRepository runs;
    private final AdminAlerts admin;
    private final Clock clock;
    private final String version;
    private final String gitCommit;
    private final Duration settle;
    private volatile Long current;

    AppRuns(AppRunRepository runs, AdminAlerts admin, Clock clock, String version, String gitCommit, Duration settle) {
        this.runs = runs;
        this.admin = admin;
        this.clock = clock;
        this.version = version;
        this.gitCommit = gitCommit;
        this.settle = settle;
    }

    @EventListener(ApplicationReadyEvent.class)
    void started() {
        long id = runs.start(clock.instant(), version, gitCommit);
        current = id;
        Thread.ofVirtual().name("app-runs-check").start(() -> {
            try {
                Thread.sleep(settle);
                checkPrevious(id);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt(); // shutting down: nothing to report
            } catch (RuntimeException e) {
                log.warn("Could not check how the previous run ended: {}", e.toString());
            }
        });
    }

    @EventListener(ContextClosedEvent.class)
    void stopped() {
        Long id = current;
        if (id != null) {
            runs.stop(id, clock.instant());
        }
    }

    /** Tells the admin if the run before {@code id} never shut down cleanly. */
    void checkPrevious(long id) {
        runs.previous(id).filter(run -> run.stoppedAt() == null).ifPresent(run -> {
            int lost = runs.endedWithoutShutdown(clock.instant().minus(Duration.ofDays(1)), id);
            log.warn("The run started at {} ended without a clean shutdown ({} such in 24 h)", run.startedAt(), lost);
            admin.notifyOncePerDay("unexpected-stop", "<b>EarlyBird restarted after an unexpected stop</b>\n"
                    + "The run that started " + IST.format(run.startedAt()) + " ended without a clean shutdown: "
                    + "out of memory, or killed. In the last 24 hours: " + lost + (lost == 1 ? " time." : " times."));
        });
    }
}
