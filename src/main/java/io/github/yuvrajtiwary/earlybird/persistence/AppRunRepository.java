package io.github.yuvrajtiwary.earlybird.persistence;

import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Starts and clean stops of the app (issue #54); a run never marked stopped ended without a clean shutdown. */
@Repository
public class AppRunRepository {

    public record AppRun(long id, Instant startedAt, Instant stoppedAt) {}

    private final JdbcClient jdbc;

    public AppRunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return the new run's id */
    public long start(Instant startedAt, String version, String gitCommit) {
        return jdbc.sql("insert into app_runs (started_at, version, git_commit) values (:at, :version, :commit) returning id")
                .param("at", Sql.ts(startedAt))
                .param("version", version)
                .param("commit", gitCommit)
                .query(Long.class)
                .single();
    }

    /** A graceful shutdown. Leaves a run that is already marked alone. */
    public void stop(long id, Instant stoppedAt) {
        jdbc.sql("update app_runs set stopped_at = :at where id = :id and stopped_at is null")
                .param("at", Sql.ts(stoppedAt))
                .param("id", id)
                .update();
    }

    /** The run started just before {@code id}, if any. */
    public Optional<AppRun> previous(long id) {
        return jdbc.sql("select id, started_at, stopped_at from app_runs where id < :id order by id desc limit 1")
                .param("id", id)
                .query((rs, row) -> new AppRun(rs.getLong("id"), Sql.instant(rs, "started_at"),
                        Sql.instant(rs, "stopped_at")))
                .optional();
    }

    /** Runs started since {@code since}, before {@code id}, that never shut down cleanly. */
    public int endedWithoutShutdown(Instant since, long id) {
        return jdbc.sql("select count(*) from app_runs where started_at >= :since and id < :id and stopped_at is null")
                .param("since", Sql.ts(since))
                .param("id", id)
                .query(Integer.class)
                .single();
    }
}
