package io.github.yuvrajtiwary.earlybird.sources.discovery;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The Common Crawl URL index ({@code index.commoncrawl.org}): the URLs each monthly crawl fetched, queryable by URL
 * prefix or domain (issue #28). Common Crawl publishes it for exactly this kind of research use.
 *
 * <p>The server is busy and flaky, as measured on 2026-11-29:
 * <ul>
 *   <li>it often answers 502 or 503, or 400 with {@code Error: ('Connection aborted' …)} when its storage fails;</li>
 *   <li>a page can arrive cut off mid-line with status 200, when the server drops the connection while streaming.</li>
 * </ul>
 * So every request is retried with growing pauses, and a page whose last line has no newline (complete pages always
 * end with one) is fetched again. If it's still cut off when the retries run out, the lines that arrived are used.
 * A 400 saying the page is invalid means the page is past the last one. Requests go one at a time, with a pause
 * between pages.
 */
public final class CommonCrawlIndex {

    private final HttpClient http;
    private final URI base;
    private final String userAgent;
    private final ObjectMapper mapper;
    private final Duration pause;
    private final List<Duration> retryWaits;

    public CommonCrawlIndex(URI base, String userAgent, ObjectMapper mapper) {
        this(base, userAgent, mapper, Duration.ofMillis(1500),
                List.of(Duration.ofSeconds(10), Duration.ofSeconds(20), Duration.ofSeconds(30), Duration.ofSeconds(45),
                        Duration.ofSeconds(60)));
    }

    CommonCrawlIndex(URI base, String userAgent, ObjectMapper mapper, Duration pause, List<Duration> retryWaits) {
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
                .followRedirects(HttpClient.Redirect.NORMAL).build();
        this.base = URI.create(base.toString().replaceAll("/+$", "") + "/");
        this.userAgent = userAgent;
        this.mapper = mapper;
        this.pause = pause;
        this.retryWaits = retryWaits;
    }

    /** The newest crawls' ids, newest first, for example {@code CC-MAIN-2026-47}. */
    public List<String> latestCrawls(int count) {
        List<String> ids = new ArrayList<>();
        for (JsonNode crawl : json(get(base.resolve("collinfo.json")))) {
            if (ids.size() < count && crawl.hasNonNull("id")) {
                ids.add(crawl.get("id").asString());
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalStateException("Common Crawl lists no crawls");
        }
        return ids;
    }

    /**
     * Hands every URL a crawl has under {@code pattern} to {@code sink}: a prefix such as {@code jobs.ashbyhq.com/*},
     * or with {@code wholeDomain} a domain and all its subdomains, such as {@code keka.com}.
     *
     * @return how many URLs there were
     */
    public int forEachUrl(String crawl, String pattern, boolean wholeDomain, Consumer<String> sink) {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("url", pattern);
        query.put("output", "json");
        query.put("fl", "url");
        if (wholeDomain) {
            query.put("matchType", "domain");
        }
        Map<String, String> pagesQuery = new LinkedHashMap<>(query);
        pagesQuery.put("showNumPages", "true");
        String pagesBody = get(endpoint(crawl, pagesQuery));
        int pages = pagesBody.isBlank() ? 0 : json(pagesBody).path("pages").asInt(0);

        int urls = 0;
        for (int page = 0; page < pages; page++) {
            sleep(pause);
            Map<String, String> pageQuery = new LinkedHashMap<>(query);
            pageQuery.put("page", String.valueOf(page));
            for (String line : page(endpoint(crawl, pageQuery)).split("\n")) {
                String url = urlOf(line);
                if (url != null) {
                    urls++;
                    sink.accept(url);
                }
            }
        }
        return urls;
    }

    private String urlOf(String line) {
        if (!line.startsWith("{")) {
            return null;
        }
        try {
            JsonNode node = mapper.readTree(line);
            return node.hasNonNull("url") ? node.get("url").asString() : null;
        } catch (JacksonException e) {
            return null; // a line cut off when the server dropped the connection
        }
    }

    private URI endpoint(String crawl, Map<String, String> query) {
        String q = query.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return base.resolve(crawl + "-index?" + q);
    }

    private JsonNode json(String body) {
        try {
            return mapper.readTree(body);
        } catch (JacksonException e) {
            throw new IllegalStateException("Common Crawl answered something other than JSON", e);
        }
    }

    /** A page of results, fetched again while it arrives cut off. */
    private String page(URI uri) {
        String body = get(uri);
        for (int attempt = 0; attempt < retryWaits.size() && !body.isEmpty() && !body.endsWith("\n"); attempt++) {
            sleep(retryWaits.get(attempt));
            body = get(uri);
        }
        return body;
    }

    /**
     * The body; "" when the index has nothing for the query (404) or the page is past the last one (400 "invalid").
     * Retries 5xx, 429, other 400s (the server's storage failing) and network errors.
     */
    private String get(URI uri) {
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(120))
                .header("User-Agent", userAgent).GET().build();
        String problem = "";
        for (int attempt = 0; attempt <= retryWaits.size(); attempt++) {
            if (attempt > 0) {
                sleep(retryWaits.get(attempt - 1));
            }
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status == 200) {
                    return response.body();
                }
                if (status == 404 || status == 400 && response.body().contains("invalid")) {
                    return "";
                }
                problem = "HTTP " + status;
                if (status != 400 && status != 429 && status < 500) {
                    break;
                }
            } catch (IOException e) {
                problem = e.getClass().getSimpleName();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            }
        }
        throw new IllegalStateException("Common Crawl index request failed (" + problem + "): " + uri.getPath());
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }
}
