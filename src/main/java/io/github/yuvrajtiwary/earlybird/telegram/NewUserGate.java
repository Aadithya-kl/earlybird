package io.github.yuvrajtiwary.earlybird.telegram;

import io.github.yuvrajtiwary.earlybird.common.RateLimiter;

/**
 * Issue #56: at most {@code perHour} new users an hour, all together, so a flood of new accounts can't drain the
 * Gemini budget, the database or Telegram's send rate. Existing users are never affected.
 */
final class NewUserGate {

    static final String KEY = "bot:new-users";

    private final RateLimiter limiter;
    private final RateLimiter.Bandwidth bandwidth;

    NewUserGate(RateLimiter limiter, int perHour) {
        this.limiter = limiter;
        this.bandwidth = new RateLimiter.Bandwidth(perHour, perHour / 3600.0);
    }

    /** True if one more new user may join now. */
    boolean admit() {
        return limiter.tryAcquire(KEY, bandwidth).isZero();
    }
}
