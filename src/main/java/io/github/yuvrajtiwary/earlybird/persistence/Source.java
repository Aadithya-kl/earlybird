package io.github.yuvrajtiwary.earlybird.persistence;

/** Careers-board platforms EarlyBird reads. Stored lowercase in {@code boards.source} and {@code postings.source}. */
public enum Source {
    GREENHOUSE, LEVER, ASHBY, KEKA;

    /**
     * The fastest a board is checked: hot boards always, every board with adaptive scheduling off (issue #18). Keka
     * has no ETag, so every check downloads the full list; 10 minutes keeps that polite. The others answer 304 when
     * nothing changed, so every 3 minutes is cheap for them, though not for Render's outbound allowance.
     */
    public int checkIntervalSeconds() {
        return this == KEKA ? 600 : 180;
    }
}
