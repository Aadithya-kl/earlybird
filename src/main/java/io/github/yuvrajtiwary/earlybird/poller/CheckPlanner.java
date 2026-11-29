package io.github.yuvrajtiwary.earlybird.poller;

import io.github.yuvrajtiwary.earlybird.config.ConditionalOnRole;
import io.github.yuvrajtiwary.earlybird.config.EarlyBirdProperties;
import io.github.yuvrajtiwary.earlybird.config.Role;
import io.github.yuvrajtiwary.earlybird.persistence.BoardRepository;
import io.github.yuvrajtiwary.earlybird.persistence.BoardRepository.Heat;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * How often each board is checked (issue #18, spec 3.6 "adaptive intervals").
 *
 * <p>Render's free plan allows 5 GB of outbound traffic a month, and every check costs about 1.3 KB of it (the API
 * request plus the database writes). Checking all 342 boards every 3 minutes came to ~5.2 GB a month, while finding
 * about one new job an hour. So checks follow the jobs:
 * <ul>
 *   <li><b>Hot</b> boards, with a live India or remote job first seen in the last {@link #HOT_WINDOW}, keep their
 *       source's fastest interval ({@link Source#checkIntervalSeconds()}: 3 minutes; Keka's 10 is 12 in whole
 *       ticks).</li>
 *   <li><b>Quiet</b> boards are checked every {@link #QUIET_MIN_INTERVAL_S} seconds, or less often when the hourly
 *       budget needs it, up to every {@link #MAX_INTERVAL_S}.</li>
 *   <li>Planned intervals are whole ticks ({@link #TICK_S}). A board is due at most 30 s early, so a 600 s interval
 *       would really be 720 s: the 9-minute tick is too early and the 12-minute one picks it up. Whole ticks keep
 *       the plan's checks per hour equal to what actually happens.</li>
 *   <li>Hot boards may use {@link #HOT_SHARE} of the budget; past that they slow down too, so the budget holds.</li>
 * </ul>
 * With {@code ADAPTIVE_SCHEDULING=false} every board gets its source's fastest interval (the spec's v1 behaviour).
 * Runs at the start of every tick, so a board turns hot within one tick of a live India job.
 */
@Service
@ConditionalOnRole(Role.POLLER)
public class CheckPlanner {

    private static final Logger log = LoggerFactory.getLogger(CheckPlanner.class);

    static final Duration HOT_WINDOW = Duration.ofDays(7);
    /** QStash calls {@code /internal/tick} every 3 minutes (the internal scheduler does the same locally). */
    static final int TICK_S = 180;
    static final int QUIET_MIN_INTERVAL_S = 3 * TICK_S;
    /** Spec 3.6: quiet boards are checked at least every 30 minutes. */
    static final int MAX_INTERVAL_S = 1800;
    static final double HOT_SHARE = 0.6;
    /** A location some user could pick: India or remote. A Postgres regex, matched case-insensitively. */
    static final String HOT_LOCATION = "(" + CatchUp.INDIA_LOCATION + "|remote|anywhere|worldwide)";

    /**
     * @param intervals     seconds between checks, per board id
     * @param checksPerHour what the plan costs: the sum of 3600 / interval
     */
    public record Plan(Map<Long, Integer> intervals, int hotBoards, int quietBoards, double checksPerHour) {}

    private final BoardRepository boards;
    private final boolean adaptive;
    private final int budget;
    private final AtomicLong planned = new AtomicLong();
    private volatile String lastSummary = "";

    @Autowired // the other constructor is for unit tests
    public CheckPlanner(BoardRepository boards, EarlyBirdProperties props, MeterRegistry meters) {
        this(boards, props.scheduler().adaptive(), props.scheduler().checksPerHour(), meters);
    }

    CheckPlanner(BoardRepository boards, boolean adaptive, int checksPerHour, MeterRegistry meters) {
        this.boards = boards;
        this.adaptive = adaptive;
        this.budget = checksPerHour;
        meters.gauge("earlybird.poller.planned.checks.per.hour", planned);
    }

    /** Works out every enabled board's interval and stores the ones that changed. */
    public Plan rebalance(Instant now) {
        List<Heat> heat = boards.heat(now.minus(HOT_WINDOW), HOT_LOCATION);
        Plan plan = adaptive ? plan(heat, budget) : fixed(heat);
        Map<Long, Integer> changed = new LinkedHashMap<>();
        for (Heat board : heat) {
            int interval = plan.intervals().get(board.id());
            if (interval != board.checkIntervalS()) {
                changed.put(board.id(), interval);
            }
        }
        int updated = changed.isEmpty() ? 0 : boards.setIntervals(changed, now);
        planned.set(Math.round(plan.checksPerHour()));

        String summary = "%d hot, %d quiet boards, ~%d checks/hour".formatted(
                plan.hotBoards(), plan.quietBoards(), Math.round(plan.checksPerHour()));
        if (updated > 0 || !summary.equals(lastSummary)) {
            log.info("Check plan: {} (budget {}{}); {} intervals changed", summary, budget,
                    adaptive ? "" : ", adaptive scheduling off", updated);
            if (adaptive && plan.checksPerHour() > budget) {
                log.warn("{} boards don't fit {} checks/hour even at {} min; raise POLLER_CHECKS_PER_HOUR or remove "
                        + "boards", heat.size(), budget, MAX_INTERVAL_S / 60);
            }
            lastSummary = summary;
        }
        return plan;
    }

    /** The budgeted plan: pure, so the arithmetic is unit-tested on its own. */
    static Plan plan(List<Heat> boards, int budgetPerHour) {
        double hotDemand = 0;
        double quietDemand = 0;
        int hot = 0;
        for (Heat b : boards) {
            if (b.hot()) {
                hot++;
                hotDemand += 3600.0 / roundUpToTicks(fastest(b.source()));
            } else {
                quietDemand += 3600.0 / quietBase(b.source());
            }
        }
        double hotScale = Math.max(1, hotDemand / (HOT_SHARE * budgetPerHour));
        double room = budgetPerHour - hotDemand / hotScale; // at least (1 - HOT_SHARE) of the budget
        double quietScale = Math.max(1, quietDemand / room);

        Map<Long, Integer> intervals = new LinkedHashMap<>();
        double checks = 0;
        for (Heat b : boards) {
            double seconds = b.hot()
                    ? roundUpToTicks(fastest(b.source())) * hotScale
                    : quietBase(b.source()) * quietScale;
            int interval = Math.min(MAX_INTERVAL_S, roundUpToTicks(seconds));
            intervals.put(b.id(), interval);
            checks += 3600.0 / interval;
        }
        return new Plan(intervals, hot, boards.size() - hot, checks);
    }

    /** Adaptive scheduling off: every board at its source's fastest interval. */
    static Plan fixed(List<Heat> boards) {
        Map<Long, Integer> intervals = new LinkedHashMap<>();
        double checks = 0;
        int hot = 0;
        for (Heat b : boards) {
            intervals.put(b.id(), fastest(b.source()));
            checks += 3600.0 / fastest(b.source());
            hot += b.hot() ? 1 : 0;
        }
        return new Plan(intervals, hot, boards.size() - hot, checks);
    }

    private static int fastest(Source source) {
        return source.checkIntervalSeconds();
    }

    private static int quietBase(Source source) {
        return roundUpToTicks(Math.max(QUIET_MIN_INTERVAL_S, fastest(source)));
    }

    private static int roundUpToTicks(double seconds) {
        return (int) Math.ceil(seconds / TICK_S - 1e-9) * TICK_S;
    }
}
