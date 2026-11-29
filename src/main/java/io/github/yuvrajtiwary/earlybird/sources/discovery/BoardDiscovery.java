package io.github.yuvrajtiwary.earlybird.sources.discovery;

import io.github.yuvrajtiwary.earlybird.enrich.FallbackTagger;
import io.github.yuvrajtiwary.earlybird.persistence.RoleCategory;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.github.yuvrajtiwary.earlybird.poller.CatchUp;
import io.github.yuvrajtiwary.earlybird.sources.JobSource.FetchResult;
import io.github.yuvrajtiwary.earlybird.sources.JobSources;
import io.github.yuvrajtiwary.earlybird.sources.SeedBoards.SeedBoard;
import io.github.yuvrajtiwary.earlybird.sources.SourceJob;
import io.github.yuvrajtiwary.earlybird.sources.discovery.BoardTokens.Candidate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Finds companies worth watching (issue #28). Harvests job-board tokens from the Common Crawl index, drops boards
 * already watched or ignored, and checks the rest against the platforms' public APIs with the same parsers the poller
 * uses. A board is kept if it lists at least one open tech job in India and at most {@link #MAX_JOBS} jobs in all.
 * The company's name and website come from {@link CompanyLookup}.
 *
 * <p>Requests run on virtual threads, at most {@link #PER_SOURCE} at a time per platform. Keka puts every company on its
 * own subdomain, so a per-host limit alone would let hundreds of requests hit Keka at once.
 */
public final class BoardDiscovery {

    /** Bigger boards are mostly jobs abroad, and slow to check on the production instance's tenth of a CPU. */
    static final int MAX_JOBS = 1000;
    static final int PER_SOURCE = 4;

    /** Where each platform's boards appear in the index: a URL prefix, or (Keka) every subdomain of a domain. */
    record Pattern(String value, boolean wholeDomain) {}

    static final List<Pattern> PATTERNS = List.of(
            new Pattern("jobs.ashbyhq.com/*", false),
            new Pattern("boards.greenhouse.io/*", false),
            new Pattern("job-boards.greenhouse.io/*", false),
            new Pattern("jobs.lever.co/*", false),
            new Pattern("keka.com", true));

    public record Found(SeedBoard board, int jobs, int indiaJobs, int indiaTechJobs) {}

    /**
     * @param harvested  distinct board tokens seen in the index, per platform
     * @param candidates tokens not watched or ignored yet, which were checked
     * @param answered   candidates whose API answered with a job list
     */
    public record Result(Map<Source, Integer> harvested, int candidates, int answered, List<Found> found,
            List<String> crawls, Duration took) {}

    private final CommonCrawlIndex index;
    private final JobSources sources;
    private final CompanyLookup companies;
    private final Consumer<String> progress;

    public BoardDiscovery(CommonCrawlIndex index, JobSources sources, CompanyLookup companies,
            Consumer<String> progress) {
        this.index = index;
        this.sources = sources;
        this.companies = companies;
        this.progress = progress;
    }

    /**
     * @param known         {@code source:token} keys (lower case) of boards already watched or ignored
     * @param maxCandidates check at most this many new boards (a quick trial run); the monthly run checks them all
     */
    public Result run(int crawlCount, Set<String> known, int maxCandidates) {
        long start = System.nanoTime();
        List<String> crawls = index.latestCrawls(crawlCount);
        Set<Candidate> harvested = new LinkedHashSet<>();
        for (String crawl : crawls) {
            for (Pattern pattern : PATTERNS) {
                int before = harvested.size();
                try {
                    int urls = index.forEachUrl(crawl, pattern.value(), pattern.wholeDomain(),
                            url -> BoardTokens.fromUrl(url).ifPresent(harvested::add));
                    progress.accept("%s %s: %d URLs, %d new tokens".formatted(crawl, pattern.value(), urls,
                            harvested.size() - before));
                } catch (IllegalStateException e) {
                    // The other crawls usually have the same boards; one failing query mustn't waste the run.
                    progress.accept("%s %s: skipped after %d new tokens (%s)".formatted(crawl, pattern.value(),
                            harvested.size() - before, e.getMessage()));
                }
            }
        }
        Map<Source, Integer> perSource = new EnumMap<>(Source.class);
        harvested.forEach(c -> perSource.merge(c.source(), 1, Integer::sum));

        List<Candidate> candidates = harvested.stream().filter(c -> !known.contains(c.key()))
                .limit(maxCandidates).toList();
        progress.accept("%d tokens harvested, %d not yet watched; checking them".formatted(harvested.size(),
                candidates.size()));
        AtomicInteger answered = new AtomicInteger();
        List<Found> found = check(candidates, answered);
        found.sort(Comparator.comparing((Found f) -> f.board().company().toLowerCase())
                .thenComparing(f -> f.board().source()));
        return new Result(perSource, candidates.size(), answered.get(), found, crawls,
                Duration.ofNanos(System.nanoTime() - start));
    }

    private List<Found> check(List<Candidate> candidates, AtomicInteger answered) {
        Map<Source, Semaphore> permits = new EnumMap<>(Source.class);
        for (Source s : Source.values()) {
            permits.put(s, new Semaphore(PER_SOURCE, true));
        }
        AtomicInteger done = new AtomicInteger();
        List<Found> found = new ArrayList<>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Optional<Found>>> futures = candidates.stream().map(c -> executor.submit(() -> {
                Semaphore p = permits.get(c.source());
                p.acquire();
                try {
                    return evaluate(c, answered);
                } finally {
                    p.release();
                    int n = done.incrementAndGet();
                    if (n % 500 == 0) {
                        progress.accept("checked %d of %d".formatted(n, candidates.size()));
                    }
                }
            })).toList();
            for (Future<Optional<Found>> f : futures) {
                join(f).ifPresent(found::add);
            }
        }
        return found;
    }

    Optional<Found> evaluate(Candidate candidate, AtomicInteger answered) {
        List<SourceJob> jobs;
        try {
            FetchResult result = sources.get(candidate.source()).fetch(candidate.token(), null, false);
            jobs = result instanceof FetchResult.Jobs j ? j.jobs() : List.of();
        } catch (RuntimeException e) { // SourceException, or a parser surprised by an odd board
            return Optional.empty(); // gone, renamed, or not a board: nothing to watch
        }
        answered.incrementAndGet();
        Optional<Counts> counts = keep(jobs);
        if (counts.isEmpty()) {
            return Optional.empty();
        }
        return companies.find(candidate.source(), candidate.token(), jobs)
                .filter(CompanyLookup.Company::listable)
                .map(c -> new Found(new SeedBoard(candidate.source(), candidate.token(), c.domain(), c.name()),
                        jobs.size(), counts.get().india(), counts.get().indiaTech()));
    }

    record Counts(int india, int indiaTech) {}

    /** The rule: at least one open tech job in India, and not a huge board. */
    static Optional<Counts> keep(List<SourceJob> jobs) {
        if (jobs.isEmpty() || jobs.size() > MAX_JOBS) {
            return Optional.empty();
        }
        int india = 0;
        int indiaTech = 0;
        for (SourceJob job : jobs) {
            if (CatchUp.isIndian(job.locationRaw())) {
                india++;
                if (job.title() != null && FallbackTagger.role(job.title()) != RoleCategory.OTHER) {
                    indiaTech++;
                }
            }
        }
        return indiaTech > 0 ? Optional.of(new Counts(india, indiaTech)) : Optional.empty();
    }

    private static <T> T join(Future<T> future) {
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }
}
