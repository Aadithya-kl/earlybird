package io.github.yuvrajtiwary.earlybird.sources.discovery;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.notFound;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import io.github.yuvrajtiwary.earlybird.persistence.Source;
import io.github.yuvrajtiwary.earlybird.sources.JobSource;
import io.github.yuvrajtiwary.earlybird.sources.JobSources;
import io.github.yuvrajtiwary.earlybird.sources.SeedBoards.SeedBoard;
import io.github.yuvrajtiwary.earlybird.sources.SourceException;
import io.github.yuvrajtiwary.earlybird.sources.SourceException.Kind;
import io.github.yuvrajtiwary.earlybird.sources.SourceJob;
import io.github.yuvrajtiwary.earlybird.sources.discovery.BoardDiscovery.Found;
import io.github.yuvrajtiwary.earlybird.sources.discovery.CompanyLookup.Company;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import tools.jackson.databind.json.JsonMapper;

/** Issue #28: which harvested boards are worth watching. */
class BoardDiscoveryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static SourceJob job(String title, String location) {
        return new SourceJob(title + location, title, "https://jobs.example.com/1", location, List.of(), null, null);
    }

    @Test
    void anOpenTechJobInIndiaIsEnough() {
        assertThat(BoardDiscovery.keep(List.of(job("Software Engineer I", "Bengaluru, India"),
                job("Account Executive", "Mumbai"), job("Backend Engineer", "Berlin"))))
                .contains(new BoardDiscovery.Counts(2, 1));
    }

    @Test
    void boardsWithoutAnIndiaTechJobOrWithTooManyJobsAreSkipped() {
        assertThat(BoardDiscovery.keep(List.of())).isEmpty();
        assertThat(BoardDiscovery.keep(List.of(job("Account Executive", "Bengaluru, India"),
                job("Software Engineer", "Austin, TX")))).isEmpty();
        List<SourceJob> huge = IntStream.range(0, BoardDiscovery.MAX_JOBS + 1)
                .mapToObj(i -> job("Software Engineer " + i, "Pune, India")).toList();
        assertThat(BoardDiscovery.keep(huge)).isEmpty();
    }

    /** Every platform lists the jobs in {@code boards} for that token, and fails for any other token. */
    private static JobSources sources(Map<String, List<SourceJob>> boards) {
        List<JobSource> all = Arrays.stream(Source.values()).<JobSource>map(source -> new JobSource() {
            @Override
            public Source source() {
                return source;
            }

            @Override
            public FetchResult fetch(String token, String etag, boolean withDescriptions) {
                List<SourceJob> jobs = boards.get(token);
                if (jobs == null) {
                    throw new SourceException(Kind.NOT_FOUND, 404, "no board " + token);
                }
                return new FetchResult.Jobs(jobs, null);
            }
        }).toList();
        return new JobSources(all);
    }

    /** Names every company after its token; "demo" is a demo board. */
    private static CompanyLookup companies() {
        return new CompanyLookup("test", JsonMapper.builder().build(), URI.create("http://unused"),
                URI.create("http://unused"), URI.create("http://unused"), "http://unused/{tenant}") {
            @Override
            public Optional<Company> find(Source source, String token, List<SourceJob> jobs) {
                return Optional.of(new Company("Co " + token, token + ".com", !token.equals("demo")));
            }
        };
    }

    @Test
    void harvestsChecksAndKeepsOnlyNewBoardsHiringTechInIndia() {
        wm.stubFor(get(urlPathEqualTo("/collinfo.json")).willReturn(okJson("[{\"id\": \"CC-MAIN-2026-47\"}]")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).willReturn(notFound()));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).withQueryParam("url", equalTo("jobs.ashbyhq.com/*"))
                .withQueryParam("showNumPages", equalTo("true")).willReturn(okJson("{\"pages\": 1}")));
        wm.stubFor(get(urlPathEqualTo("/CC-MAIN-2026-47-index")).withQueryParam("url", equalTo("jobs.ashbyhq.com/*"))
                .withQueryParam("page", equalTo("0")).willReturn(aResponse().withBody("""
                        {"url": "https://jobs.ashbyhq.com/hiring/one"}
                        {"url": "https://jobs.ashbyhq.com/hiring/two"}
                        {"url": "https://jobs.ashbyhq.com/watched"}
                        {"url": "https://jobs.ashbyhq.com/abroad"}
                        {"url": "https://jobs.ashbyhq.com/demo"}
                        {"url": "https://jobs.ashbyhq.com/gone"}
                        {"url": "https://jobs.ashbyhq.com/robots.txt"}
                        """)));
        var index = new CommonCrawlIndex(URI.create(wm.baseUrl()), "test", JsonMapper.builder().build(),
                Duration.ZERO, List.of());
        var sources = sources(Map.of(
                "hiring", List.of(job("Backend Engineer", "Hyderabad, India"), job("Designer", "Pune, India")),
                "watched", List.of(job("Backend Engineer", "Pune, India")),
                "abroad", List.of(job("Backend Engineer", "London, UK")),
                "demo", List.of(job("Backend Engineer", "Pune, India"))));
        List<String> progress = Collections.synchronizedList(new ArrayList<>());

        BoardDiscovery.Result result = new BoardDiscovery(index, sources, companies(), progress::add)
                .run(3, Set.of("ashby:watched"), Integer.MAX_VALUE);

        assertThat(result.harvested()).containsEntry(Source.ASHBY, 5);
        assertThat(result.candidates()).isEqualTo(4); // hiring, abroad, demo, gone
        assertThat(result.answered()).isEqualTo(3);   // "gone" is a 404
        assertThat(result.found()).extracting(Found::board)
                .containsExactly(new SeedBoard(Source.ASHBY, "hiring", "hiring.com", "Co hiring"));
        assertThat(result.found().getFirst().indiaJobs()).isEqualTo(2);
        assertThat(result.found().getFirst().indiaTechJobs()).isEqualTo(1);
        assertThat(result.crawls()).containsExactly("CC-MAIN-2026-47");
        assertThat(progress).anyMatch(line -> line.contains("jobs.ashbyhq.com/*: 7 URLs, 5 new tokens"));
    }
}
