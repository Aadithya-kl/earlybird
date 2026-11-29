package io.github.yuvrajtiwary.earlybird.sources.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.github.yuvrajtiwary.earlybird.sources.discovery.BoardTokens.Candidate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Issue #28: URLs as the Common Crawl index lists them, turned into job boards. */
class BoardTokensTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "https://jobs.ashbyhq.com/1password, ASHBY, 1password",
        "https://jobs.ashbyhq.com/Notion/3f2a1c9e-1b2c-4d5e-8f90-123456789abc, ASHBY, notion",
        "https://job-boards.greenhouse.io/airbnb/jobs/7234123, GREENHOUSE, airbnb",
        "https://boards.greenhouse.io/postman?gh_src=abc, GREENHOUSE, postman",
        "https://boards.greenhouse.io/embed/job_board?for=stripe&b=https%3A%2F%2Fstripe.com, GREENHOUSE, stripe",
        "https://jobs.lever.co/acronaviation/4c1d2e3f-aaaa-bbbb-cccc-1234567890ab/apply, LEVER, acronaviation",
        "https://academian.keka.com/careers/jobdetails/12345, KEKA, academian",
        "https://Tarento.keka.com/careers/, KEKA, tarento",
    })
    void boardUrlsGiveTheirPlatformAndToken(String url, Source source, String token) {
        assertThat(BoardTokens.fromUrl(url)).contains(new Candidate(source, token));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
        "https://jobs.lever.co/robots.txt",
        "https://jobs.ashbyhq.com/",
        "https://jobs.ashbyhq.com/api/non-user-graphql",
        "https://boards.greenhouse.io/embed/job_app?token=7234123",
        "https://www.keka.com/careers",
        "https://academian.keka.com/hrm/login",
        "https://help.keka.com/careers/article",
        "https://careers.example.com/jobs/123",
        "https://jobs.ashbyhq.com/a b",
        "https://jobs.ashbyhq.com/%E0%A4%A",
        "not a url",
    })
    void otherUrlsGiveNothing(String url) {
        assertThat(BoardTokens.fromUrl(url)).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"GREENHOUSE, Stripe, greenhouse:stripe", "KEKA, academian, keka:academian"})
    void keysIgnoreCase(Source source, String token, String key) {
        assertThat(Candidate.key(source, token)).isEqualTo(key);
    }
}
