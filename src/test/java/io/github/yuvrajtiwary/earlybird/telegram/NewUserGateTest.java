package io.github.yuvrajtiwary.earlybird.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.yuvrajtiwary.earlybird.common.TokenBucketRateLimiter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

/** Issue #56: new users are let in up to the hourly ceiling, then one more as each share of the hour passes. */
class NewUserGateTest {

    /** A clock the test moves forward. */
    private static final class Ticking extends Clock {
        Instant now = Instant.parse("2026-11-30T10:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void lettingInStopsAtTheCeilingAndRefillsOverTheHour() {
        Ticking clock = new Ticking();
        NewUserGate gate = new NewUserGate(new TokenBucketRateLimiter(clock), 3);

        assertThat(gate.admit()).isTrue();
        assertThat(gate.admit()).isTrue();
        assertThat(gate.admit()).isTrue();
        assertThat(gate.admit()).isFalse(); // the fourth new user in the same hour waits

        clock.now = clock.now.plus(Duration.ofMinutes(20)); // a third of an hour: room for one more
        assertThat(gate.admit()).isTrue();
        assertThat(gate.admit()).isFalse();
    }
}
