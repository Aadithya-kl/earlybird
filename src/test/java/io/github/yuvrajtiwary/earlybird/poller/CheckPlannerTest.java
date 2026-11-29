package io.github.yuvrajtiwary.earlybird.poller;

import static io.github.yuvrajtiwary.earlybird.persistence.Source.ASHBY;
import static io.github.yuvrajtiwary.earlybird.persistence.Source.GREENHOUSE;
import static io.github.yuvrajtiwary.earlybird.persistence.Source.KEKA;
import static io.github.yuvrajtiwary.earlybird.persistence.Source.LEVER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.yuvrajtiwary.earlybird.persistence.BoardRepository;
import io.github.yuvrajtiwary.earlybird.persistence.BoardRepository.Heat;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Issue #18: board checks fit an hourly budget, so Render's 5 GB/month outbound allowance holds. */
class CheckPlannerTest {

    private final List<Heat> boards = new ArrayList<>();

    private void add(Source source, int count, boolean hot) {
        for (int i = 0; i < count; i++) {
            boards.add(new Heat(boards.size() + 1, source, source.checkIntervalSeconds(), hot));
        }
    }

    private int intervalOf(CheckPlanner.Plan plan, Source source, boolean hot) {
        Heat board = boards.stream().filter(b -> b.source() == source && b.hot() == hot).findFirst().orElseThrow();
        return plan.intervals().get(board.id());
    }

    /** Ticks come every 3 minutes, so any other interval would be stretched to the next whole tick anyway. */
    private static void assertWholeTicks(CheckPlanner.Plan plan) {
        assertThat(plan.intervals().values()).allSatisfy(s -> assertThat(s % CheckPlanner.TICK_S).isZero());
    }

    /** Production on 2026-11-29: 18 of 342 boards had a live India or remote job in the last week. */
    @Test
    void underBudgetHotBoardsKeepTheirFastestIntervalAndQuietOnesAreCheckedEveryNineMinutes() {
        add(GREENHOUSE, 9, true);
        add(ASHBY, 6, true);
        add(LEVER, 2, true);
        add(KEKA, 1, true);
        add(GREENHOUSE, 138, false);
        add(ASHBY, 65, false);
        add(LEVER, 42, false);
        add(KEKA, 79, false);

        CheckPlanner.Plan plan = CheckPlanner.plan(boards, 3000);

        assertThat(intervalOf(plan, GREENHOUSE, true)).isEqualTo(180);
        assertThat(intervalOf(plan, KEKA, true)).isEqualTo(720); // Keka's 10 minutes, as the whole ticks it really is
        assertThat(intervalOf(plan, GREENHOUSE, false)).isEqualTo(540);
        assertThat(intervalOf(plan, KEKA, false)).isEqualTo(720);
        assertThat(plan.hotBoards()).isEqualTo(18);
        assertThat(plan.quietBoards()).isEqualTo(324);
        // 17 hot x 20 + 1 hot Keka x 5 + 245 quiet x 6.67 + 79 quiet Keka x 5, down from ~5,550 checks an hour
        assertThat(plan.checksPerHour()).isCloseTo(2373.3, within(0.5));
        assertWholeTicks(plan);
    }

    @Test
    void quietBoardsAreCheckedLessOftenWhenTheBudgetNeedsIt() {
        add(GREENHOUSE, 60, true);   // 1,200 checks an hour
        add(GREENHOUSE, 500, false); // 3,333 an hour at 9 minutes: too many for the 1,800 left

        CheckPlanner.Plan plan = CheckPlanner.plan(boards, 3000);

        assertThat(intervalOf(plan, GREENHOUSE, true)).isEqualTo(180);
        assertThat(intervalOf(plan, GREENHOUSE, false)).isEqualTo(1080); // 1,000 s, rounded up to 6 ticks
        assertThat(plan.checksPerHour()).isLessThanOrEqualTo(3000).isGreaterThan(2800);
        assertWholeTicks(plan);
    }

    @Test
    void quietBoardsAreStillCheckedEveryThirtyMinutesWhenThereAreTooManyForTheBudget() {
        add(ASHBY, 3000, false);

        CheckPlanner.Plan plan = CheckPlanner.plan(boards, 3000);

        assertThat(plan.intervals().values()).containsOnly(CheckPlanner.MAX_INTERVAL_S);
        assertThat(plan.checksPerHour()).isEqualTo(6000.0); // over budget: the planner logs a warning
    }

    @Test
    void hotBoardsSlowDownRatherThanTakeMoreThanTheirShareOfTheBudget() {
        add(LEVER, 150, true);  // 3,000 an hour at 3 minutes; their share is 60% = 1,800
        add(LEVER, 100, false);

        CheckPlanner.Plan plan = CheckPlanner.plan(boards, 3000);

        assertThat(intervalOf(plan, LEVER, true)).isEqualTo(360); // 300 s, rounded up to 2 ticks
        assertThat(intervalOf(plan, LEVER, false)).isEqualTo(540);
        assertThat(plan.checksPerHour()).isCloseTo(1500 + 666.7, within(0.5)).isLessThanOrEqualTo(3000);
        assertWholeTicks(plan);
    }

    @Test
    void withAdaptiveSchedulingOffEveryBoardIsCheckedAtItsFastestInterval() {
        add(GREENHOUSE, 2, false);
        add(KEKA, 1, false);
        add(ASHBY, 1, true);

        CheckPlanner.Plan plan = CheckPlanner.fixed(boards);

        assertThat(intervalOf(plan, GREENHOUSE, false)).isEqualTo(180);
        assertThat(intervalOf(plan, KEKA, false)).isEqualTo(600);
        assertThat(intervalOf(plan, ASHBY, true)).isEqualTo(180);
        assertThat(plan.checksPerHour()).isCloseTo(66, within(0.5));
    }

    @Test
    void rebalanceStoresOnlyTheIntervalsThatChanged() {
        Instant now = Instant.parse("2026-11-29T08:00:00Z");
        BoardRepository repository = mock(BoardRepository.class);
        when(repository.heat(now.minus(CheckPlanner.HOT_WINDOW), CheckPlanner.HOT_LOCATION)).thenReturn(List.of(
                new Heat(1, GREENHOUSE, 180, true),   // hot, already at 3 minutes
                new Heat(2, GREENHOUSE, 180, false),  // went quiet
                new Heat(3, KEKA, 720, false),        // quiet, already at 12 minutes
                new Heat(4, ASHBY, 540, true)));      // just turned hot
        when(repository.setIntervals(anyMap(), any())).thenReturn(2);

        var planner = new CheckPlanner(repository, true, 3000, new SimpleMeterRegistry());
        planner.rebalance(now);

        verify(repository).setIntervals(Map.of(2L, 540, 4L, 180), now);
    }

    @Test
    void rebalanceWritesNothingWhenNothingChanged() {
        Instant now = Instant.parse("2026-11-29T08:00:00Z");
        BoardRepository repository = mock(BoardRepository.class);
        when(repository.heat(any(), any())).thenReturn(List.of(new Heat(1, GREENHOUSE, 180, false)));

        new CheckPlanner(repository, false, 3000, new SimpleMeterRegistry()).rebalance(now);

        verify(repository, never()).setIntervals(anyMap(), any());
    }

    @Test
    void indianAndRemoteLocationsMakeABoardHot() {
        Pattern hot = Pattern.compile(CheckPlanner.HOT_LOCATION, Pattern.CASE_INSENSITIVE);

        assertThat(List.of("Bengaluru, India", "Gurugram", "Remote - India", "Remote", "Anywhere", "Hyderabad / Pune",
                "Lucknow, Uttar Pradesh")) // issue #33: a city only the tagger used to know
                .allSatisfy(l -> assertThat(hot.matcher(l).find()).as(l).isTrue());
        assertThat(List.of("San Francisco, CA", "London, UK", "Berlin", "Singapore", "Indianapolis, IN",
                "Indiana, United States"))
                .allSatisfy(l -> assertThat(hot.matcher(l).find()).as(l).isFalse());
    }
}
