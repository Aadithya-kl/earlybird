package io.github.yuvrajtiwary.earlybird.matching;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.yuvrajtiwary.earlybird.persistence.Alert;
import io.github.yuvrajtiwary.earlybird.persistence.Board;
import io.github.yuvrajtiwary.earlybird.persistence.Posting;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.github.yuvrajtiwary.earlybird.persistence.User;
import io.github.yuvrajtiwary.earlybird.support.IntegrationTest;
import io.github.yuvrajtiwary.earlybird.support.PipelineFixtures;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Issue #16: a new job on a Keka careers portal reaches a matching user like any other board's job. */
@IntegrationTest
class KekaPipelineIT extends PipelineFixtures {

    private void stubKeka(String tenant, String jobsJson) {
        fake.stubFor(get(urlPathEqualTo("/keka/" + tenant + "/careers/api/jobs/default/active")).willReturn(okJson(jobsJson)));
    }

    @Test
    void aNewKekaJobIsCheckedEveryTenMinutesAndReachesAMatchingUser() {
        // Other classes' open postings still waiting to be tagged would be drained below and alerted to this user
        // too; only ours should reach them (as in CatchUpIT).
        jdbc.sql("update postings set closed_at = now() where closed_at is null").update();
        User keen = activeUser(55);
        String tenant = "keka" + UUID.randomUUID().toString().substring(0, 8);
        boards.insertIfAbsent(Source.KEKA, tenant, "Keka Co " + tenant);
        Board board = boards.find(Source.KEKA, tenant).orElseThrow();
        assertThat(board.checkIntervalS()).isEqualTo(600); // no ETag on Keka, so checked less often

        stubKeka(tenant, "[]");
        checker.check(board); // baseline: nothing open yet

        stubKeka(tenant, """
                [{"id": 4242, "title": "Backend Engineer (Java)",
                  "description": "<p>Build APIs in Java and Spring Boot on PostgreSQL, with Kafka. Freshers welcome.</p>",
                  "experience": "0 - 2", "departmentName": "Engineering", "publishedOn": "%s",
                  "jobLocations": [{"name": "Bangalore", "city": "Bengaluru", "countryName": "India"}]}]
                """.formatted(Instant.now()));
        checker.check(reload(board));

        Posting posting = postings.findByBoard(board.id()).stream().filter(p -> p.externalId().equals("4242"))
                .findFirst().orElseThrow();
        assertThat(posting.source()).isEqualTo(Source.KEKA);
        assertThat(posting.baseline()).isFalse();
        assertThat(posting.locationRaw()).isEqualTo("Bengaluru, India");
        assertThat(posting.url()).endsWith("/keka/" + tenant + "/careers/jobdetails/4242");
        assertThat(posting.descriptionText()).startsWith("Experience required: 0 - 2 years.");

        tagging.drain();

        Alert alert = awaitAlert(keen, posting.id(), Alert.Status.SENT);
        assertThat(alert.mode()).isEqualTo(Alert.Mode.INSTANT);
        assertThat(messagesTo(keen)).singleElement().satisfies(m -> assertThat(m)
                .contains("Backend Engineer (Java)", "Keka Co " + tenant, "/careers/jobdetails/4242"));
    }
}
