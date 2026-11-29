package io.github.yuvrajtiwary.earlybird.poller;

import io.github.yuvrajtiwary.earlybird.common.Cities;
import io.github.yuvrajtiwary.earlybird.persistence.Board;
import io.github.yuvrajtiwary.earlybird.persistence.BoardRepository;
import io.github.yuvrajtiwary.earlybird.persistence.PostingRepository;
import io.github.yuvrajtiwary.earlybird.persistence.PostingRepository.CatchUpCandidate;
import io.github.yuvrajtiwary.earlybird.sources.JobSource.FetchResult;
import io.github.yuvrajtiwary.earlybird.sources.JobSources;
import io.github.yuvrajtiwary.earlybird.sources.SourceException;
import io.github.yuvrajtiwary.earlybird.sources.SourceJob;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Nightly catch-up (issue #14). Jobs already open on a board's first check are stored but, unless published in the
 * 48 hours before it, never tagged, so they can't match anyone. Catch-up fetches descriptions for the open ones
 * located in India, newest first, and stores them. The tagging worker then tags them after any live jobs.
 *
 * <p>They never become instant or digest alerts (see {@code Matcher}); they feed recent matches and /jobs.
 * {@link #MAX_PER_RUN} keeps the Gemini cost to about 134 calls a night, leaving most of the daily budget for
 * live jobs and resumes.
 */
public class CatchUp {

    private static final Logger log = LoggerFactory.getLogger(CatchUp.class);

    static final int MAX_PER_RUN = 2000;
    /** Older dated jobs are left alone: anything posted over a month ago is likely filled or stale. */
    static final Duration MAX_AGE = Duration.ofDays(30);
    /**
     * A location naming India, a major Indian city, or remote India. A Postgres regex, matched case-insensitively
     * ({@code ~*}); {@link #isIndian} applies the same pattern in Java.
     *
     * <p>Names must be whole words, so "Indiana" and "Indianapolis" don't count (issue #24). Postgres spells word
     * boundaries {@code \m}/{@code \M} and Java {@code \b}, so the pattern asks for a non-letter or the start/end
     * of the text instead, which both understand. The class names both cases so it doesn't depend on how each engine
     * folds case in a negated class.
     *
     * <p>The city names come from {@link Cities#names()}, the list the tagger and matcher use, so a city one of them
     * knows is never missed by the other (issue #33). They are joined as they are, not with {@code Pattern.quote}:
     * its {@code \Q...\E} means nothing to Postgres. That is safe only while every name is letters and spaces.
     */
    public static final String INDIA_LOCATION = "(^|[^a-zA-Z])"
            + "(india|" + String.join("|", Cities.names()) + ")"
            + "([^a-zA-Z]|$)";

    private static final java.util.regex.Pattern INDIA =
            java.util.regex.Pattern.compile(INDIA_LOCATION, java.util.regex.Pattern.CASE_INSENSITIVE);

    public record Result(int candidates, int boards, int described, int boardsFailed) {}

    private final PostingRepository postings;
    private final BoardRepository boards;
    private final JobSources sources;
    private final Clock clock;

    public CatchUp(PostingRepository postings, BoardRepository boards, JobSources sources, Clock clock) {
        this.postings = postings;
        this.boards = boards;
        this.sources = sources;
        this.clock = clock;
    }

    public static boolean isIndian(String location) {
        return location != null && INDIA.matcher(location).find();
    }

    public Result run() {
        Instant now = clock.instant();
        List<CatchUpCandidate> candidates = postings.catchUpCandidates(INDIA_LOCATION, now.minus(MAX_AGE), MAX_PER_RUN);
        Map<Long, List<CatchUpCandidate>> byBoard = candidates.stream()
                .collect(Collectors.groupingBy(CatchUpCandidate::boardId));
        int described = 0, failed = 0;
        for (var entry : byBoard.entrySet()) {
            Optional<Board> board = boards.findById(entry.getKey());
            if (board.isEmpty() || !board.get().enabled()) {
                continue;
            }
            try {
                described += describe(board.get(), entry.getValue(), now);
            } catch (SourceException e) {
                failed++; // the board's own checks report its health; catch-up just tries again tomorrow
                log.info("Catch-up skipped board {}: {}", board.get().id(), e.getMessage());
            }
        }
        var result = new Result(candidates.size(), byBoard.size(), described, failed);
        log.info("Catch-up: {}", result);
        return result;
    }

    /** One list call with descriptions per board (Greenhouse content=true; the others list them anyway). */
    private int describe(Board board, List<CatchUpCandidate> wanted, Instant now) {
        var source = sources.get(board.source());
        if (!(source.fetch(board.token(), null, true) instanceof FetchResult.Jobs(List<SourceJob> jobs, String ignored))) {
            return 0;
        }
        Map<String, String> descriptions = new HashMap<>();
        for (SourceJob job : jobs) {
            if (job.description() != null && !job.description().isBlank()) {
                descriptions.put(job.externalId(), job.description());
            }
        }
        int described = 0;
        for (CatchUpCandidate c : wanted) {
            String description = descriptions.get(c.externalId());
            if (description != null && postings.fillCatchUpDescription(c.postingId(), description, now)) {
                described++;
            }
        }
        return described;
    }
}
