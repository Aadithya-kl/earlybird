package io.github.yuvrajtiwary.earlybird.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BoardRepository {

    private static final int MAX_ERROR_LENGTH = 500;

    private final JdbcClient jdbc;

    public BoardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Adds a board unless (source, token) already exists. Safe to run on every startup (seed loading). */
    public boolean insertIfAbsent(Source source, String token, String company) {
        return jdbc.sql("""
                        insert into boards (source, token, company, check_interval_s)
                        values (:source, :token, :company, :interval)
                        on conflict (source, token) do nothing
                        """)
                .param("source", Sql.db(source))
                .param("interval", source.checkIntervalSeconds())
                .param("token", token)
                .param("company", company)
                .update() == 1;
    }

    /**
     * Sets the company's website domain (for its logo) when it differs from what's stored. Run with seed loading,
     * so a domain added or fixed in the seed file reaches boards that already exist.
     */
    public boolean updateDomain(Source source, String token, String domain) {
        return jdbc.sql("""
                        update boards set domain = cast(:domain as text)
                        where source = :source and token = :token and domain is distinct from cast(:domain as text)
                        """)
                .param("source", Sql.db(source))
                .param("token", token)
                .param("domain", domain)
                .update() == 1;
    }

    public Optional<Board> findById(long id) {
        return jdbc.sql("select * from boards where id = :id").param("id", id).query(BoardRepository::map).optional();
    }

    public Optional<Board> find(Source source, String token) {
        return jdbc.sql("select * from boards where source = :source and token = :token")
                .param("source", Sql.db(source))
                .param("token", token)
                .query(BoardRepository::map)
                .optional();
    }

    /** Boards that may fail this many checks in a row before they are switched off (spec section 8). */
    public static final int DISABLE_AFTER_FAILURES = 20;
    /** However often a board fails, it's retried at least hourly until it's disabled. */
    public static final int MAX_BACKOFF_SECONDS = 3600;

    /**
     * Enabled boards whose next check is due. A board checked at 10:00:05 is due again at 10:03:05, so up to 30 s
     * early counts as due: otherwise a tick at 10:03:00 would skip it and a 3-minute board would be checked every 6.
     */
    public List<Board> findDue(Instant now) {
        return findDue(now, Integer.MAX_VALUE);
    }

    /** At most {@code limit} due boards in all, those waiting longest first (issue #18). */
    public List<Board> findDue(Instant now, int limit) {
        return jdbc.sql("""
                        select * from boards
                        where enabled and (next_check_at is null or next_check_at <= :soon)
                        order by next_check_at nulls first, id
                        limit :limit
                        """)
                .param("soon", Sql.ts(now.plusSeconds(30)))
                .param("limit", limit)
                .query(BoardRepository::map)
                .list();
    }

    /**
     * Due boards: at most {@code limit} that have been checked before, plus at most {@code firstChecks} that never
     * have (issue #28), each group longest-waiting first. A first check downloads every job with its description,
     * so when discovery adds hundreds of boards at once they spread over many ticks, and boards already watched
     * keep their places.
     */
    public List<Board> findDue(Instant now, int limit, int firstChecks) {
        return jdbc.sql("""
                        (select * from boards
                         where enabled and last_success_at is not null
                           and (next_check_at is null or next_check_at <= :soon)
                         order by next_check_at nulls first, id
                         limit :limit)
                        union all
                        (select * from boards
                         where enabled and last_success_at is null
                           and (next_check_at is null or next_check_at <= :soon)
                         order by next_check_at nulls first, id
                         limit :firstChecks)
                        """)
                .param("soon", Sql.ts(now.plusSeconds(30)))
                .param("limit", limit)
                .param("firstChecks", firstChecks)
                .query(BoardRepository::map)
                .list();
    }

    /** An enabled board, and whether it's hot: see {@link #heat}. */
    public record Heat(long id, Source source, int checkIntervalS, boolean hot) {}

    /**
     * Every enabled board, marked hot if it has a live (non-baseline) posting first seen since {@code hotSince}
     * whose location matches {@code hotLocation}, a Postgres regex matched case-insensitively (issue #18).
     */
    public List<Heat> heat(Instant hotSince, String hotLocation) {
        return jdbc.sql("""
                        select b.id, b.source, b.check_interval_s, h.board_id is not null as hot
                        from boards b
                        left join (select distinct board_id from postings
                                   where not baseline and first_seen_at >= :since and location_raw ~* :location) h
                               on h.board_id = b.id
                        where b.enabled
                        order by b.id
                        """)
                .param("since", Sql.ts(hotSince))
                .param("location", hotLocation)
                .query((rs, row) -> new Heat(rs.getLong("id"), Sql.enumOf(Source.class, rs.getString("source")),
                        rs.getInt("check_interval_s"), rs.getBoolean("hot")))
                .list();
    }

    /**
     * Stores new check intervals (issue #18) and returns how many boards changed. When a board's interval gets
     * shorter and it isn't failing, its next check moves forward to its last check plus the new interval, so a
     * board that just turned hot doesn't wait out its old, longer interval. A failing board keeps its backoff.
     */
    public int setIntervals(Map<Long, Integer> intervals, Instant now) {
        Map<Integer, List<Long>> byInterval = new TreeMap<>();
        intervals.forEach((id, interval) -> byInterval.computeIfAbsent(interval, i -> new ArrayList<>()).add(id));
        int changed = 0;
        for (Map.Entry<Integer, List<Long>> group : byInterval.entrySet()) {
            changed += jdbc.sql("""
                            update boards set check_interval_s = :interval,
                                next_check_at = case
                                    when :interval < check_interval_s and consecutive_failures = 0
                                    then least(next_check_at,
                                               coalesce(last_checked_at, :now) + make_interval(secs => :interval))
                                    else next_check_at end
                            where id in (:ids) and check_interval_s <> :interval
                            """)
                    .param("interval", group.getKey())
                    .param("now", Sql.ts(now))
                    .param("ids", group.getValue())
                    .update();
        }
        return changed;
    }

    public List<Board> findDisabled() {
        return jdbc.sql("select * from boards where not enabled order by id").query(BoardRepository::map).list();
    }

    /** A disabled board answered again: back to normal checks from the next tick. */
    public void reEnable(long id, Instant now) {
        jdbc.sql("""
                        update boards set enabled = true, consecutive_failures = 0, consecutive_empty_checks = 0,
                            last_error = null, next_check_at = :now
                        where id = :id
                        """)
                .param("now", Sql.ts(now)).param("id", id).update();
    }

    public List<Board> findEnabled() {
        return jdbc.sql("select * from boards where enabled order by id").query(BoardRepository::map).list();
    }

    /** A full, believed response: resets the failure counters and remembers the job count and ETag. */
    public void recordSuccess(long id, Instant now, int jobCount, String etag) {
        jdbc.sql("""
                        update boards set last_checked_at = :now, last_success_at = :now, consecutive_failures = 0,
                            consecutive_empty_checks = 0, last_error = null, last_job_count = :jobCount, etag = :etag,
                            next_check_at = :now + make_interval(secs => check_interval_s)
                        where id = :id
                        """)
                .param("now", Sql.ts(now))
                .param("jobCount", jobCount)
                .param("etag", etag)
                .param("id", id)
                .update();
    }

    /** 304 Not Modified: the board answered, nothing changed. */
    public void recordNotModified(long id, Instant now) {
        jdbc.sql("""
                        update boards set last_checked_at = :now, last_success_at = :now, consecutive_failures = 0,
                            consecutive_empty_checks = 0, last_error = null,
                            next_check_at = :now + make_interval(secs => check_interval_s)
                        where id = :id
                        """)
                .param("now", Sql.ts(now))
                .param("id", id)
                .update();
    }

    /**
     * The check failed (HTTP error, timeout, unreadable response). Backoff: the n-th failure in a row waits
     * interval × 2^(n-1), at most an hour (3, 6, 12, 24, 48, 60 min…); the 20th in a row disables the board.
     *
     * @return true if this failure disabled the board
     */
    public boolean recordFailure(long id, Instant now, String error) {
        return jdbc.sql("""
                        update boards set last_checked_at = :now, consecutive_failures = consecutive_failures + 1,
                            last_error = :error, next_check_at = :now + make_interval(secs => least(:maxBackoff,
                                check_interval_s * power(2, least(consecutive_failures, 10))::int)),
                            enabled = consecutive_failures + 1 < :disableAfter
                        where id = :id
                        returning not enabled
                        """)
                .param("now", Sql.ts(now))
                .param("error", truncate(error))
                .param("maxBackoff", MAX_BACKOFF_SECONDS)
                .param("disableAfter", DISABLE_AFTER_FAILURES)
                .param("id", id)
                .query(Boolean.class)
                .optional().orElse(false);
    }

    /**
     * A board that had jobs answered "0 jobs": counted as a failure (same backoff) and ignored until it repeats
     * 3 times.
     *
     * @return true if this disabled the board
     */
    public boolean recordSuspiciousEmpty(long id, Instant now, String error) {
        return jdbc.sql("""
                        update boards set last_checked_at = :now, consecutive_failures = consecutive_failures + 1,
                            consecutive_empty_checks = consecutive_empty_checks + 1, last_error = :error,
                            next_check_at = :now + make_interval(secs => least(:maxBackoff,
                                check_interval_s * power(2, least(consecutive_failures, 10))::int)),
                            enabled = consecutive_failures + 1 < :disableAfter
                        where id = :id
                        returning not enabled
                        """)
                .param("now", Sql.ts(now))
                .param("error", truncate(error))
                .param("maxBackoff", MAX_BACKOFF_SECONDS)
                .param("disableAfter", DISABLE_AFTER_FAILURES)
                .param("id", id)
                .query(Boolean.class)
                .optional().orElse(false);
    }

    private static String truncate(String error) {
        return error == null || error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
    }

    static Board map(ResultSet rs, int row) throws SQLException {
        return new Board(
                rs.getLong("id"),
                Sql.enumOf(Source.class, rs.getString("source")),
                rs.getString("token"),
                rs.getString("company"),
                rs.getBoolean("enabled"),
                rs.getInt("check_interval_s"),
                Sql.instant(rs, "next_check_at"),
                Sql.instant(rs, "last_checked_at"),
                Sql.instant(rs, "last_success_at"),
                rs.getInt("consecutive_failures"),
                rs.getString("last_error"),
                Sql.intOrNull(rs, "last_job_count"),
                Sql.instant(rs, "created_at"),
                rs.getInt("consecutive_empty_checks"),
                rs.getString("etag"));
    }
}
