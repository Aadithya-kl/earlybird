package io.github.yuvrajtiwary.earlybird.matching;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.yuvrajtiwary.earlybird.persistence.Alert;
import io.github.yuvrajtiwary.earlybird.persistence.Board;
import io.github.yuvrajtiwary.earlybird.persistence.Posting;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.github.yuvrajtiwary.earlybird.persistence.User;
import io.github.yuvrajtiwary.earlybird.poller.CatchUp;
import io.github.yuvrajtiwary.earlybird.support.IntegrationTest;
import io.github.yuvrajtiwary.earlybird.support.PipelineFixtures;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Issue #14 end to end: a job already open on its board's first check, posted 10 days earlier in Bengaluru, is
 * stored untagged. Catch-up gives it a description, tagging tags it, and then it is a recent match and shows in
 * /jobs, but never an instant or digest alert. A London job on the same board is left alone.
 */
@IntegrationTest
class CatchUpIT extends PipelineFixtures {

    @Autowired CatchUp catchUp;
    @Autowired Matcher matcher;

    private static final String CONTENT = "&lt;p&gt;Build APIs in Java and Spring Boot on PostgreSQL, with Kafka. "
            + "0-2 years of experience. Freshers welcome.&lt;/p&gt;";

    private static String job(String id, String title, String location, Instant published) {
        return "{\"id\": " + id + ", \"title\": \"" + title + "\", \"absolute_url\": \"https://jobs.example.com/" + id
                + "\", \"location\": {\"name\": \"" + location + "\"}, \"first_published\": \"" + published
                + "\", \"content\": \"" + CONTENT + "\", \"departments\": []}";
    }

    @Test
    void olderIndiaJobsAreCaughtUpForRecentMatchesAndJobsButNeverAlertedLive() throws Exception {
        // Other classes' open, tagged postings would compete for this user's top picks; only ours should count.
        jdbc.sql("update postings set closed_at = now() where closed_at is null").update();
        User keen = activeUser(55);
        Instant tenDaysAgo = Instant.now().minus(Duration.ofDays(10)).truncatedTo(ChronoUnit.SECONDS);

        String token = "catchup-" + UUID.randomUUID().toString().substring(0, 8);
        boards.insertIfAbsent(Source.GREENHOUSE, token, "Catch " + token);
        Board board = boards.find(Source.GREENHOUSE, token).orElseThrow();
        fake.stubFor(get(urlPathEqualTo(path(board))).withQueryParam("content", equalTo("true")).willReturn(okJson(
                "{\"jobs\": [" + job("701", "Backend Engineer (Java)", "Bengaluru, India", tenDaysAgo) + ", "
                        + job("702", "Backend Engineer (Java), UK", "London, United Kingdom", tenDaysAgo) + "]}")));
        checker.check(board); // the baseline: both jobs stored, neither described (posted long before)

        Posting india = byExternalId(board, "701");
        Posting london = byExternalId(board, "702");
        assertThat(india.baseline()).isTrue();
        assertThat(india.descriptionText()).isNull();

        CatchUp.Result result = catchUp.run();

        assertThat(result.described()).isGreaterThanOrEqualTo(1);
        assertThat(posting(india.id()).descriptionText()).contains("Spring Boot");
        assertThat(posting(london.id()).descriptionText()).isNull(); // not in India: left alone

        tagging.drain();
        assertThat(matcher.createAlerts(india.id())).isEmpty(); // old news: no live alert,
        assertThat(alert(keen, india.id())).isNull();            // instant or digest

        // /jobs lists it, with its real posting time, and doing so creates nothing.
        assertThat(matcher.best(keen.id(), 5)).singleElement().satisfies(m -> {
            assertThat(m.title()).isEqualTo("Backend Engineer (Java)");
            assertThat(m.url()).isEqualTo("https://jobs.example.com/701");
            assertThat(m.postedAt()).isEqualTo(tenDaysAgo);
            assertThat(m.score()).isGreaterThanOrEqualTo(55);
        });
        assertThat(alert(keen, india.id())).isNull();

        // Recent matches (after setup or a /prefs change) send it, saying when it was posted.
        assertThat(matcher.sendTo(keen.id())).isEqualTo(1);
        awaitAlert(keen, india.id(), Alert.Status.SENT);
        assertThat(messagesTo(keen)).singleElement().satisfies(m -> assertThat(m)
                .contains("Backend Engineer (Java)", "posted 10 days ago", "One of your best open matches right now"));
        assertThat(matcher.sendTo(keen.id())).isZero(); // never the same job twice

        // A second run finds nothing new to fetch for this board.
        assertThat(catchUp.run().described()).isZero();
    }

    private Posting byExternalId(Board board, String externalId) {
        return postings.findByBoard(board.id()).stream().filter(p -> p.externalId().equals(externalId)).findFirst()
                .orElseThrow();
    }
}
