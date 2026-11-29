package io.github.yuvrajtiwary.earlybird.sources.discovery;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/** Issue #28: the Common Crawl index client copes with a busy server and cut-off pages. */
class CommonCrawlIndexTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private CommonCrawlIndex index(int retries) {
        return new CommonCrawlIndex(URI.create(wm.baseUrl()), "EarlyBirdBot/test", JsonMapper.builder().build(),
                Duration.ZERO, java.util.Collections.nCopies(retries, Duration.ofMillis(10)));
    }

    @Test
    void listsTheNewestCrawlsFirst() {
        wm.stubFor(get(urlPathEqualTo("/collinfo.json")).willReturn(okJson("""
                [{"id": "CC-MAIN-2026-47", "name": "November 2026"}, {"id": "CC-MAIN-2026-43"},
                 {"id": "CC-MAIN-2026-39"}, {"id": "CC-MAIN-2026-34"}]""")));

        assertThat(index(0).latestCrawls(3)).containsExactly("CC-MAIN-2026-47", "CC-MAIN-2026-43", "CC-MAIN-2026-39");
    }

    @Test
    void readsEveryPageRetryingBusyAnswersAndSkippingCutOffLines() {
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).withQueryParam("showNumPages", equalTo("true"))
                .willReturn(okJson("{\"pages\": 2, \"pageSize\": 5, \"blocks\": 8}")));
        // Page 0: the server is busy once, then answers.
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).withQueryParam("page", equalTo("0"))
                .inScenario("busy").whenScenarioStateIs(Scenario.STARTED).willSetStateTo("ok")
                .willReturn(aResponse().withStatus(502)));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).withQueryParam("page", equalTo("0"))
                .inScenario("busy").whenScenarioStateIs("ok").willReturn(aResponse().withBody("""
                        {"url": "https://jobs.ashbyhq.com/1password"}
                        {"url": "https://jobs.ashbyhq.com/notion/abc"}
                        """)));
        // Page 1 was cut off in the middle of its last line.
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).withQueryParam("page", equalTo("1"))
                .willReturn(aResponse().withBody("{\"url\": \"https://jobs.ashbyhq.com/ramp\"}\n{\"url\": \"https://jobs.as")));

        List<String> urls = new ArrayList<>();
        int count = index(2).forEachUrl("CC-MAIN-2026-47", "jobs.ashbyhq.com/*", false, urls::add);

        assertThat(urls).containsExactly("https://jobs.ashbyhq.com/1password", "https://jobs.ashbyhq.com/notion/abc",
                "https://jobs.ashbyhq.com/ramp");
        assertThat(count).isEqualTo(3);
        wm.verify(getRequestedFor(urlPathEqualTo("/CC-MAIN-2026-47-index"))
                .withQueryParam("url", equalTo("jobs.ashbyhq.com/*")).withQueryParam("fl", equalTo("url")));
    }

    /** Measured on 2026-11-29: a 400 with "Connection aborted" is the server's storage failing; it passes. */
    @Test
    void aFailing400IsRetriedAndAnInvalidPageIsTheEnd() {
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-39-index")).withQueryParam("showNumPages", equalTo("true"))
                .willReturn(okJson("{\"pages\": 2}")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-39-index")).withQueryParam("page", equalTo("0"))
                .inScenario("storage").whenScenarioStateIs(Scenario.STARTED).willSetStateTo("ok")
                .willReturn(aResponse().withStatus(400)
                        .withBody("Error: ('Connection aborted.', RemoteDisconnected('Remote end closed'))")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-39-index")).withQueryParam("page", equalTo("0"))
                .inScenario("storage").whenScenarioStateIs("ok")
                .willReturn(aResponse().withBody("{\"url\": \"https://jobs.lever.co/acme\"}\n")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-39-index")).withQueryParam("page", equalTo("1"))
                .willReturn(aResponse().withStatus(400)
                        .withBody("{\"message\": \"Page 1 invalid: First Page is 0, Last Page is 0\"}")));
        List<String> urls = new ArrayList<>();

        index(2).forEachUrl("CC-MAIN-2026-39", "jobs.lever.co/*", false, urls::add);

        assertThat(urls).containsExactly("https://jobs.lever.co/acme");
        wm.verify(1, getRequestedFor(urlPathEqualTo("/CC-MAIN-2026-39-index")).withQueryParam("page", equalTo("1")));
    }

    /** A page cut off mid-stream (no final newline) is fetched again. */
    @Test
    void aCutOffPageIsFetchedAgain() {
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-34-index")).withQueryParam("showNumPages", equalTo("true"))
                .willReturn(okJson("{\"pages\": 1}")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-34-index")).withQueryParam("page", equalTo("0"))
                .inScenario("cut").whenScenarioStateIs(Scenario.STARTED).willSetStateTo("whole")
                .willReturn(aResponse().withBody("{\"url\": \"https://jobs.lever.co/a\"}\n{\"url\": \"https://jo")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-34-index")).withQueryParam("page", equalTo("0"))
                .inScenario("cut").whenScenarioStateIs("whole").willReturn(aResponse().withBody(
                        "{\"url\": \"https://jobs.lever.co/a\"}\n{\"url\": \"https://jobs.lever.co/b\"}\n")));
        List<String> urls = new ArrayList<>();

        index(2).forEachUrl("CC-MAIN-2026-34", "jobs.lever.co/*", false, urls::add);

        assertThat(urls).containsExactly("https://jobs.lever.co/a", "https://jobs.lever.co/b");
    }

    @Test
    void aWholeDomainQueryAsksForSubdomainsAndNothingFoundIsEmpty() {
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-43-index")).willReturn(notFound()));
        List<String> urls = new ArrayList<>();

        assertThat(index(0).forEachUrl("CC-MAIN-2026-43", "keka.com", true, urls::add)).isZero();
        assertThat(urls).isEmpty();
        wm.verify(getRequestedFor(urlPathEqualTo("/CC-MAIN-2026-43-index"))
                .withQueryParam("matchType", equalTo("domain")).withQueryParam("showNumPages", equalTo("true")));
    }

    @Test
    void givesUpAfterTheLastRetry() {
        wm.stubFor(get(urlPathEqualTo("/collinfo.json")).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> index(2).latestCrawls(3)).hasMessageContaining("HTTP 503");
        wm.verify(3, getRequestedFor(urlPathEqualTo("/collinfo.json")));
    }
}
