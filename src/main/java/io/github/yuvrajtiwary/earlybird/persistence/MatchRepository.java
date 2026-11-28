package io.github.yuvrajtiwary.earlybird.persistence;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads for the matcher. */
@Repository
public class MatchRepository {

    public record Candidate(long userId, long chatId, Profile profile) {}

    public record TaggedPosting(Posting posting, PostingTags tags) {}

    private final JdbcClient jdbc;

    public MatchRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Active users who want this role category and haven't had an alert for this posting. The GIN index on
     * {@code profiles.roles} answers "roles contains X"; location, experience and scoring happen in Java, where
     * the rules are readable and unit-tested.
     */
    public List<Candidate> candidates(RoleCategory category, UUID postingId) {
        return jdbc.sql("""
                        select u.id as uid, u.chat_id, pr.*
                        from users u
                        join profiles pr on pr.user_id = u.id
                        where u.status = 'active'
                          and pr.roles @> array[cast(:category as text)]
                          and not exists (select 1 from alerts a where a.user_id = u.id and a.posting_id = :posting)
                        """)
                .param("category", Sql.db(category))
                .param("posting", postingId)
                .query((rs, row) -> new Candidate(rs.getLong("uid"), rs.getLong("chat_id"), ProfileRepository.map(rs, row)))
                .list();
    }

    public Optional<TaggedPosting> findTagged(UUID postingId) {
        return jdbc.sql("select * from postings p join posting_tags t on t.posting_id = p.id where p.id = :id")
                .param("id", postingId)
                .query((rs, row) -> new TaggedPosting(PostingRepository.map(rs, row), PostingTagsRepository.map(rs, row)))
                .optional();
    }

    /**
     * Open, tagged, non-repost postings in these categories, posted since {@code since} (the board's publish time,
     * else when we first saw them), that haven't been sent to the user. Used for recent matches.
     */
    public List<TaggedPosting> recentFor(long userId, Collection<RoleCategory> roles, Instant since) {
        return open(roles, since, userId);
    }

    /** The same postings whether or not they were sent to anyone: the user's open matches for /jobs (issue #14). */
    public List<TaggedPosting> openFor(Collection<RoleCategory> roles, Instant since) {
        return open(roles, since, null);
    }

    private List<TaggedPosting> open(Collection<RoleCategory> roles, Instant since, Long unsentTo) {
        if (roles.isEmpty()) {
            return List.of();
        }
        String unsent = unsentTo == null ? ""
                : " and not exists (select 1 from alerts a where a.user_id = :u and a.posting_id = p.id)";
        var query = jdbc.sql("""
                        select * from postings p join posting_tags t on t.posting_id = p.id
                        where coalesce(p.source_published_at, p.first_seen_at) >= :since
                          and p.closed_at is null and not p.is_repost
                          and t.role_category = any(:roles)
                        """ + unsent)
                .param("since", Sql.ts(since))
                .param("roles", Sql.enumArray(roles));
        if (unsentTo != null) {
            query = query.param("u", unsentTo);
        }
        return query.query((rs, row) -> new TaggedPosting(PostingRepository.map(rs, row), PostingTagsRepository.map(rs, row)))
                .list();
    }
}
