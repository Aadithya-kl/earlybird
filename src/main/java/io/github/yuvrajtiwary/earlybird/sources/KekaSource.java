package io.github.yuvrajtiwary.earlybird.sources;

import static io.github.yuvrajtiwary.earlybird.sources.JsonStream.text;

import io.github.yuvrajtiwary.earlybird.persistence.Source;
import java.net.URI;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Keka careers portals (issue #16): {@code GET https://{company}.keka.com/careers/api/jobs/default/active}. It
 * returns every active job of the company's default portal in one response, with the description HTML, locations,
 * an experience band and {@code publishedOn}. There's no pagination, no auth and no ETag, so every check is a full
 * download; Keka boards are therefore checked every 10 minutes ({@link Source#checkIntervalSeconds()}).
 *
 * <p>Only paths under {@code /careers} are requested, as Keka's robots.txt allows. A company that turned its portal
 * off answers 200 with an HTML page, which fails JSON parsing and so counts as a bad response.
 */
public final class KekaSource implements JobSource {

    /** {@code {tenant}} is replaced by the board token, the company's keka.com subdomain. */
    public static final String DEFAULT_BASE_URL = "https://{tenant}.keka.com";

    private final SourceHttp http;
    private final ObjectMapper mapper;
    private final String baseUrlTemplate;

    public KekaSource(SourceHttp http, ObjectMapper mapper, String baseUrlTemplate) {
        if (!baseUrlTemplate.contains("{tenant}")) {
            throw new IllegalArgumentException("Keka base URL needs a {tenant} placeholder: " + baseUrlTemplate);
        }
        this.http = http;
        this.mapper = mapper;
        this.baseUrlTemplate = baseUrlTemplate.replaceAll("/+$", "");
    }

    @Override
    public Source source() {
        return Source.KEKA;
    }

    @Override
    public FetchResult fetch(String token, String etag, boolean withDescriptions) {
        String base = baseUrlTemplate.replace("{tenant}", token);
        SourceHttp.Result<List<SourceJob>> result = http.get(URI.create(base + "/careers/api/jobs/default/active"), null,
                body -> {
                    List<SourceJob> jobs = new ArrayList<>();
                    JsonStream.forEachInArray(mapper, body, null, job -> addIfValid(jobs, job, base));
                    return jobs;
                });
        return switch (result) {
            case SourceHttp.Result.NotModified<List<SourceJob>> ignored -> new FetchResult.NotModified(); // never sent
            case SourceHttp.Result.Ok<List<SourceJob>>(List<SourceJob> jobs, String ignored) -> new FetchResult.Jobs(jobs, null);
        };
    }

    private static void addIfValid(List<SourceJob> jobs, JsonNode job, String base) {
        String id = text(job, "id");
        String title = text(job, "title");
        if (id == null || title == null) {
            return;
        }
        jobs.add(new SourceJob(
                id,
                title,
                base + "/careers/jobdetails/" + id,
                location(job),
                List.of(nullToEmpty(text(job, "departmentName"))).stream().filter(d -> !d.isBlank()).toList(),
                publishedAt(text(job, "publishedOn")),
                description(job)));
    }

    /** "Bengaluru, India / Indore, India": each place with its own country, since one job can span countries. */
    static String location(JsonNode job) {
        List<String> places = new ArrayList<>();
        for (JsonNode loc : job.path("jobLocations")) {
            String city = text(loc, "city") != null ? text(loc, "city") : text(loc, "name");
            String country = text(loc, "countryName");
            String place = city == null ? country : country == null || city.equalsIgnoreCase(country) ? city : city + ", " + country;
            if (place != null && !place.isBlank() && !places.contains(place)) {
                places.add(place);
            }
        }
        return places.isEmpty() ? null : String.join(" / ", places);
    }

    /** Keka uses 0001-01-01 as "no date"; anything before 2000 is treated as unknown. */
    static Instant publishedAt(String iso) {
        if (iso == null) {
            return null;
        }
        try {
            Instant at = OffsetDateTime.parse(iso.endsWith("Z") || iso.matches(".*[+-]\\d\\d:\\d\\d$") ? iso : iso + "Z")
                    .toInstant();
            return at.isBefore(Instant.parse("2000-01-01T00:00:00Z")) ? null : at;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** The experience band first (it's the clearest seniority signal Keka gives), then the description. */
    private static String description(JsonNode job) {
        String experience = text(job, "experience");
        String body = HtmlText.toPlainText(text(job, "description"));
        String text = (experience == null || experience.isBlank() ? "" : "Experience required: " + experience.strip()
                + (experience.toLowerCase().contains("year") ? "" : " years") + ".\n\n") + nullToEmpty(body);
        return HtmlText.normalize(text);
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
