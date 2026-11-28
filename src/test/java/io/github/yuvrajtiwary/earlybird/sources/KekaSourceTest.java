package io.github.yuvrajtiwary.earlybird.sources;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.github.yuvrajtiwary.earlybird.sources.JobSource.FetchResult;
import io.github.yuvrajtiwary.earlybird.sources.SourceException.Kind;
import io.github.yuvrajtiwary.earlybird.support.Fixtures;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

/** Against a real Keka response (Tarento, 3 of its jobs) saved as a fixture (issue #16). */
class KekaSourceTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private KekaSource source;

    @BeforeEach
    void setUp() {
        // Production timeouts: these tests are about parsing, and a busy laptop can miss the 0.8 s of TestHttp.fast().
        source = new KekaSource(new SourceHttp(TestHttp.USER_AGENT), TestHttp.MAPPER, wm.baseUrl() + "/keka/{tenant}");
    }

    private List<SourceJob> fetch(String tenant, String body) {
        wm.stubFor(get(urlPathEqualTo("/keka/" + tenant + "/careers/api/jobs/default/active")).willReturn(okJson(body)));
        return ((FetchResult.Jobs) source.fetch(tenant, null, false)).jobs();
    }

    @Test
    void parsesJobsWithDirectLinksPlacesAndDates() {
        List<SourceJob> jobs = fetch("tarento", Fixtures.read("keka/tarento-jobs.json"));

        assertThat(jobs).hasSize(3);
        SourceJob first = jobs.getFirst();
        assertThat(first.externalId()).isEqualTo("90034");
        assertThat(first.title()).isEqualTo("AI ML Ops Engineer");
        assertThat(first.url()).isEqualTo(wm.baseUrl() + "/keka/tarento/careers/jobdetails/90034");
        assertThat(first.locationRaw()).isEqualTo("Bengaluru, India / Indore, India");
        assertThat(first.departments()).containsExactly("Digital");
        assertThat(first.publishedAt()).isEqualTo(Instant.parse("2026-09-25T11:54:59.393Z"));
    }

    @Test
    void theExperienceBandLeadsTheDescription() {
        List<SourceJob> jobs = fetch("tarento", Fixtures.read("keka/tarento-jobs.json"));

        assertThat(jobs.get(0).description()).startsWith("Experience required: 3-5 Years.").hasSizeGreaterThan(500);
        assertThat(jobs.get(1).description()).startsWith("Experience required: 4 - 6 years."); // "years" added
        assertThat(jobs).allSatisfy(j -> assertThat(j.description()).doesNotContain("<p>", "<li>"));
    }

    @Test
    void neverSendsAnEtagAndAlwaysReturnsAFullList() {
        fetch("tarento", Fixtures.read("keka/tarento-jobs.json"));

        assertThat(source.fetch("tarento", "W/\"old\"", false)).isInstanceOf(FetchResult.Jobs.class);
        assertThat(wm.findAll(getRequestedFor(urlPathEqualTo("/keka/tarento/careers/api/jobs/default/active"))))
                .allSatisfy(r -> assertThat(r.containsHeader("If-None-Match")).isFalse());
    }

    @Test
    void placeholderAndMissingDatesAreUnknownAndJobsWithoutIdsAreSkipped() {
        List<SourceJob> jobs = fetch("odd", """
                [{"id": 1, "title": "QA Engineer", "publishedOn": "0001-01-01T00:00:00",
                  "jobLocations": [{"name": "Remote", "countryName": null}]},
                 {"id": 2, "title": "Intern", "jobLocations": []},
                 {"title": "No id"}]
                """);

        assertThat(jobs).extracting(SourceJob::externalId).containsExactly("1", "2");
        assertThat(jobs).allSatisfy(j -> assertThat(j.publishedAt()).isNull());
        assertThat(jobs.get(0).locationRaw()).isEqualTo("Remote");
        assertThat(jobs.get(1).locationRaw()).isNull();
        assertThat(KekaSource.publishedAt("2026-11-26T11:42:27.74Z")).isEqualTo(Instant.parse("2026-11-26T11:42:27.74Z"));
        assertThat(KekaSource.publishedAt("2026-11-26T11:42:27")).isEqualTo(Instant.parse("2026-11-26T11:42:27Z"));
        assertThat(KekaSource.publishedAt("soon")).isNull();
    }

    /** A company that switched its portal off gets an HTML page with status 200, not JSON. */
    @Test
    void aDisabledPortalIsABadResponse() {
        wm.stubFor(get(urlPathEqualTo("/keka/gone/careers/api/jobs/default/active")).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "text/html").withBody("<html><title>Invalid Tenant</title></html>")));

        assertThatThrownBy(() -> source.fetch("gone", null, false))
                .isInstanceOfSatisfying(SourceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.BAD_RESPONSE));
    }

    @Test
    void kekaBoardsAreCheckedLessOftenAndTheTemplateNeedsATenant() {
        assertThat(source.source()).isEqualTo(Source.KEKA);
        assertThat(Source.KEKA.checkIntervalSeconds()).isEqualTo(600);
        assertThat(Source.GREENHOUSE.checkIntervalSeconds()).isEqualTo(180);
        assertThatThrownBy(() -> new KekaSource(TestHttp.fast(), TestHttp.MAPPER, "https://keka.com"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
