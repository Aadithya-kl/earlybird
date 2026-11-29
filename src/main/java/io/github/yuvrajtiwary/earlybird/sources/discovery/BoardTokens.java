package io.github.yuvrajtiwary.earlybird.sources.discovery;

import io.github.yuvrajtiwary.earlybird.persistence.Source;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns a URL the Common Crawl index saw into the job board it belongs to (issue #28): {@code
 * job-boards.greenhouse.io/<token>/jobs/123}, {@code jobs.ashbyhq.com/<token>/...}, {@code jobs.lever.co/<token>/...}
 * or {@code <tenant>.keka.com/careers/...}. Paths that aren't boards (robots.txt, embeds, assets) give nothing.
 * Tokens are lower case: the platforms' APIs don't care, and it keeps one company from appearing twice.
 */
final class BoardTokens {

    record Candidate(Source source, String token) {
        String key() {
            return key(source, token);
        }

        static String key(Source source, String token) {
            return source.name().toLowerCase(Locale.ROOT) + ":" + token.toLowerCase(Locale.ROOT);
        }
    }

    private static final Pattern TOKEN = Pattern.compile("[a-z0-9][a-z0-9._-]{0,80}");
    /** First path segments on the board hosts that are pages or files, not companies. */
    private static final Set<String> NOT_TOKENS = Set.of("robots.txt", "embed", "favicon.ico", "api", "static",
            "assets", "sitemap.xml", "careers", "jobs", "www", "_next", "v1", "job_app", "app", "login", "help",
            "support", "cdn-cgi", "static-assets", "favicon.png", "manifest.json");
    /** keka.com subdomains that belong to Keka itself. */
    private static final Set<String> NOT_TENANTS = Set.of("www", "app", "help", "developers", "blog", "cdn", "login",
            "partners", "status", "api", "support", "academy", "ess", "docs", "community");

    private BoardTokens() {}

    static Optional<Candidate> fromUrl(String url) {
        URI uri;
        try {
            uri = URI.create(url.strip());
        } catch (IllegalArgumentException e) {
            return Optional.empty(); // the index holds some malformed URLs
        }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        List<String> segments = Arrays.stream(uri.getRawPath() == null ? new String[0] : uri.getRawPath().split("/"))
                .filter(s -> !s.isEmpty()).toList();
        return switch (host) {
            case "jobs.ashbyhq.com" -> first(Source.ASHBY, segments);
            case "jobs.lever.co" -> first(Source.LEVER, segments);
            case "boards.greenhouse.io", "job-boards.greenhouse.io" -> segments.size() >= 2
                    && segments.get(0).equals("embed")
                    ? queryValue(uri, "for").flatMap(t -> token(Source.GREENHOUSE, t))
                    : first(Source.GREENHOUSE, segments);
            default -> host.endsWith(".keka.com") && !segments.isEmpty()
                    && segments.get(0).equalsIgnoreCase("careers")
                    ? keka(host.substring(0, host.length() - ".keka.com".length()))
                    : Optional.empty();
        };
    }

    private static Optional<Candidate> first(Source source, List<String> segments) {
        return segments.isEmpty() ? Optional.empty() : token(source, segments.get(0));
    }

    private static Optional<Candidate> keka(String tenant) {
        return tenant.contains(".") || NOT_TENANTS.contains(tenant) ? Optional.empty() : token(Source.KEKA, tenant);
    }

    private static Optional<Candidate> token(Source source, String raw) {
        String token;
        try {
            token = URLDecoder.decode(raw, StandardCharsets.UTF_8).strip().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return Optional.empty(); // a broken %-escape
        }
        if (NOT_TOKENS.contains(token) || !TOKEN.matcher(token).matches()) {
            return Optional.empty();
        }
        return Optional.of(new Candidate(source, token));
    }

    private static Optional<String> queryValue(URI uri, String name) {
        if (uri.getRawQuery() == null) {
            return Optional.empty();
        }
        return Arrays.stream(uri.getRawQuery().split("&"))
                .map(p -> p.split("=", 2))
                .filter(p -> p.length == 2 && p[0].equals(name))
                .map(p -> p[1])
                .findFirst();
    }
}
