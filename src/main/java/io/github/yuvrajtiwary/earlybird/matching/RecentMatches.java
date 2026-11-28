package io.github.yuvrajtiwary.earlybird.matching;

import java.time.Instant;
import java.util.List;

/**
 * A user's best open matches, beyond the live alert stream (spec 1.1 and 3.9; widened in issue #14).
 *
 * <p>"Recent matches" go out right after onboarding or a profile change: up to 3 good matches among open jobs
 * posted in the last 30 days, so a new user sees value at once. {@link #best} backs the /jobs command.
 */
public interface RecentMatches {

    /** Sends up to 3 recent matches the user hasn't been alerted about. @return how many were sent */
    int sendTo(long userId);

    /** The user's best open matches right now, best first. A view only: no alerts are created. */
    List<OpenMatch> best(long userId, int limit);

    /**
     * @param postedAt when the job went up: the board's publish time, or when we first saw it if it appeared
     *                 after we started watching; null when unknown (Lever lists no publish time)
     */
    record OpenMatch(String title, String company, String url, List<String> cities, String locationRaw,
            String workMode, int score, Instant postedAt) {}
}
