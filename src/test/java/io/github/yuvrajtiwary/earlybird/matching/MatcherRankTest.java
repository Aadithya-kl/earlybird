package io.github.yuvrajtiwary.earlybird.matching;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.yuvrajtiwary.earlybird.common.Ids;
import io.github.yuvrajtiwary.earlybird.persistence.MatchRepository.TaggedPosting;
import io.github.yuvrajtiwary.earlybird.persistence.Posting;
import io.github.yuvrajtiwary.earlybird.persistence.PostingTags;
import io.github.yuvrajtiwary.earlybird.persistence.PostingTags.EmploymentType;
import io.github.yuvrajtiwary.earlybird.persistence.PostingTags.RemoteScope;
import io.github.yuvrajtiwary.earlybird.persistence.PostingTags.Seniority;
import io.github.yuvrajtiwary.earlybird.persistence.PostingTags.Tagger;
import io.github.yuvrajtiwary.earlybird.persistence.PostingTags.WorkMode;
import io.github.yuvrajtiwary.earlybird.persistence.Profile;
import io.github.yuvrajtiwary.earlybird.persistence.RoleCategory;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Issue #14: how recent matches and /jobs choose and order a user's open matches. */
class MatcherRankTest {

    private static final Instant NOW = Instant.parse("2026-11-29T12:00:00Z");
    private static final Profile FRESHER = new Profile(1, List.of(RoleCategory.BACKEND), List.of("Bengaluru"), false,
            false, 0, false, List.of("Java", "Spring Boot", "PostgreSQL"), List.of(), 2025, 55, 10, null, null, NOW);

    private static TaggedPosting job(String company, String title, String city, List<String> skills, Instant published,
            boolean baseline) {
        var id = Ids.newId();
        var posting = new Posting(id, 1, Source.GREENHOUSE, id.toString(), "https://jobs.example.com/" + id, title, company,
                city + ", India", List.of(), published, NOW.minus(Duration.ofDays(1)), NOW, 0, null, "h", null, false,
                null, baseline);
        var tags = new PostingTags(id, RoleCategory.BACKEND, Seniority.JUNIOR, 0.0, 2.0, true, EmploymentType.FULL_TIME,
                WorkMode.ONSITE, RemoteScope.UNKNOWN, List.of(city), List.of("IN"), skills, "Backend role.",
                Tagger.FALLBACK, null, NOW);
        return new TaggedPosting(posting, tags);
    }

    @Test
    void bestScoreFirstThenTheNewerJob() {
        var strong = job("Acme", "Backend Engineer", "Bengaluru", List.of("Java", "Spring Boot"), NOW.minus(Duration.ofDays(9)), true);
        var weakNew = job("Beta", "Backend Engineer", "Bengaluru", List.of("Java", "Go", "Rust"), NOW.minus(Duration.ofDays(1)), true);
        var weakOld = job("Gamma", "Backend Engineer", "Bengaluru", List.of("Java", "Go", "Rust"), NOW.minus(Duration.ofDays(20)), true);

        List<Matcher.Pick> ranked = Matcher.rank(List.of(weakOld, weakNew, strong), FRESHER, 5);

        assertThat(ranked).extracting(p -> p.posting().posting().company()).containsExactly("Acme", "Beta", "Gamma");
    }

    @Test
    void oneRolePostedForSeveralCitiesIsOneJobAndLimitsApply() {
        var pune = job("Acme", "Backend Engineer", "Pune", List.of("Java"), NOW, false);
        var bengaluru = job("Acme", "Backend Engineer", "Bengaluru", List.of("Java"), NOW, false); // exact city: higher
        var other = job("Acme", "Data Engineer", "Bengaluru", List.of("Java"), NOW, false);
        var elsewhere = job("Delta", "Backend Engineer", "Bengaluru", List.of("Java"), NOW, false);

        List<Matcher.Pick> ranked = Matcher.rank(List.of(pune, bengaluru, other, elsewhere), FRESHER, 2);

        assertThat(ranked).hasSize(2);
        assertThat(ranked).extracting(p -> p.posting().posting().company() + "/" + p.posting().posting().title())
                .doesNotHaveDuplicates();
    }

    @Test
    void postedAtIsThePublishTimeOrFirstSightButUnknownForUndatedBaselineJobs() {
        Instant published = NOW.minus(Duration.ofDays(4));
        var dated = new Matcher.Pick(job("A", "T", "Bengaluru", List.of(), published, true), null);
        var live = new Matcher.Pick(job("B", "T", "Bengaluru", List.of(), null, false), null);
        var undatedBaseline = new Matcher.Pick(job("C", "T", "Bengaluru", List.of(), null, true), null);

        assertThat(dated.postedAt()).isEqualTo(published);
        assertThat(live.postedAt()).isEqualTo(live.posting().posting().firstSeenAt());
        assertThat(undatedBaseline.postedAt()).isNull(); // a Lever job already open when we started watching
    }
}
