package org.javaconference.generator;

import io.yupiik.fusion.framework.api.container.Types;
import io.yupiik.fusion.framework.api.scope.ApplicationScoped;
import io.yupiik.fusion.framework.build.api.json.JsonModel;
import io.yupiik.fusion.framework.build.api.json.JsonProperty;
import io.yupiik.fusion.framework.build.api.lifecycle.Destroy;
import io.yupiik.fusion.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Reads the conference data files ({@code data/YYYY/*.json}, one {@link ConferenceData} per file),
 * validates them and produces the full {@link Conference} list. The year is the name of the directory
 * a file lives in (the authoritative year). Locations are geocoded through Nominatim, parsing the
 * response with {@link JsonMapper}.
 */
@ApplicationScoped
public class ConferenceReader implements AutoCloseable {
    private static final long DEFAULT_REQUEST_INTERVAL_MILLIS = 1_100L;
    private static final long MAX_BACKOFF_MILLIS = 10_000L;
    private static final int LOCATION_LOOKUP_ATTEMPTS = 6;
    private static final String STATIC_SEED_RESOURCE = "/locations.properties";
    static final Path DEFAULT_PERSISTED_CACHE = Path.of("locations-cache.properties");
    private static final Pattern YEAR_DIRECTORY = Pattern.compile("\\d{4}");
    private static final Pattern HTTP_URL = Pattern.compile("https?://\\S+");
    private static final List<String> FORMATS = List.of("in-person", "hybrid", "online");

    private final Logger logger = Logger.getLogger(getClass().getSimpleName());
    private final JsonMapper json;
    private final ConcurrentLazyClient client;
    private final long requestIntervalMillis;
    private final Path persistedCachePath;

    public ConferenceReader(final JsonMapper json) {
        this(json, null, DEFAULT_REQUEST_INTERVAL_MILLIS, DEFAULT_PERSISTED_CACHE);
    }

    /**
     * All-options constructor, exposed {@code protected} so tests can wire every knob (an injected
     * client to stub retries, a short request interval, and a custom persisted-cache path) through a
     * single entry point instead of a proliferation of test-only overloads.
     *
     * @param json                the JSON mapper used to decode geocoder responses
     * @param injectedClient      an optional {@link HttpClient} to use instead of the lazy-built one
     * @param requestIntervalMillis the delay enforced between live lookups (pacing / rate limit)
     * @param persistedCachePath  where successful live lookups are stored for offline reuse
     */
    protected ConferenceReader(final JsonMapper json, final HttpClient injectedClient, final long requestIntervalMillis,
                               final Path persistedCachePath) {
        this.json = json;
        this.client = new ConcurrentLazyClient(injectedClient);
        this.requestIntervalMillis = requestIntervalMillis;
        this.persistedCachePath = persistedCachePath;
    }

    @Destroy
    public void close() {
        client.close();
    }

    private HttpClient client() {
        return client.get();
    }

    /** Lazy, close-once HttpClient so the executor/tls pools are only spun up on first geocode. */
    private static final class ConcurrentLazyClient {
        private volatile HttpClient value;
        private final boolean closeOnDestroy;

        private ConcurrentLazyClient() {
            this(null);
        }

        private ConcurrentLazyClient(final HttpClient injected) {
            this.closeOnDestroy = injected == null; // an injected client belongs to the test, never close it
            this.value = injected;
        }

        HttpClient get() {
            var current = value;
            if (current == null) {
                synchronized (this) {
                    current = value;
                    if (current == null) {
                        value = current = HttpClient.newBuilder()
                                .executor(java.util.concurrent.ForkJoinPool.commonPool())
                                .followRedirects(HttpClient.Redirect.ALWAYS)
                                .build();
                    }
                }
            }
            return current;
        }

        void close() {
            if (closeOnDestroy) {
                final var toClose = value;
                value = null;
                if (toClose != null) {
                    toClose.close();
                }
            }
        }
    }

    /**
     * Reads every {@code <dataDir>/YYYY/*.json} file and returns the conferences grouped by year, each
     * year sorted by start date then name. Locations are geocoded on the way (public Nominatim) while
     * respecting its rate limit.
     *
     * @param dataDir the data directory holding one sub-directory per year
     * @throws IllegalArgumentException listing every invalid file at once, so a contributor can fix them in one go
     */
    public Map<Integer, List<Conference>> read(final Path dataDir) throws IOException {
        if (!Files.isDirectory(dataDir)) {
            throw new IllegalArgumentException("Data directory not found: " + dataDir);
        }
        final var errors = new ArrayList<String>();
        final var parsed = new TreeMap<Integer, List<Parsed>>();
        try (final var years = Files.list(dataDir)) {
            for (final var yearDir : years.filter(Files::isDirectory).sorted().toList()) {
                final var dirName = yearDir.getFileName().toString();
                if (!YEAR_DIRECTORY.matcher(dirName).matches()) {
                    errors.add(yearDir + ": directory name must be a 4-digit year");
                    continue;
                }
                final int year = Integer.parseInt(dirName);
                try (final var files = Files.list(yearDir)) {
                    for (final var file : files.filter(f -> f.getFileName().toString().endsWith(".json")).sorted().toList()) {
                        try {
                            parsed.computeIfAbsent(year, y -> new ArrayList<>()).add(parse(file, year));
                        } catch (final IllegalArgumentException e) {
                            errors.add(file + ": " + e.getMessage());
                        }
                    }
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalArgumentException(errors.size() + " invalid data file(s):\n  " + String.join("\n  ", errors));
        }

        final var locations = new LocationCache();
        final var grouped = new TreeMap<Integer, List<Conference>>();
        parsed.forEach((year, items) -> grouped.put(year, items.stream()
                .sorted(java.util.Comparator.comparing((Parsed it) -> ConferenceDates.sortKey(it.data().startDate()))
                        .thenComparing(it -> it.data().name(), String.CASE_INSENSITIVE_ORDER))
                .map(it -> toConference(it.data(), it.locationName(), locations))
                .toList()));
        return java.util.Collections.unmodifiableMap(grouped); // keeps the years sorted
    }

    // --- data file -> validated model ----------------------------------------

    private Parsed parse(final Path file, final int year) {
        final ConferenceData data;
        try {
            data = json.fromBytes(ConferenceData.class, Files.readAllBytes(file));
        } catch (final IOException | RuntimeException e) {
            throw new IllegalArgumentException("not a valid conference JSON document: " + e.getMessage(), e);
        }
        return new Parsed(data, validate(data, year));
    }

    /** Validates the data and returns the location name used for display and geocoding. */
    private String validate(final ConferenceData data, final int year) {
        require(data.name(), "name");
        require(data.website(), "website");
        requireUrl(data.website(), "website");

        final var format = data.format() == null || data.format().isBlank() ? "in-person" : data.format();
        if (!FORMATS.contains(format)) {
            throw new IllegalArgumentException("format must be one of " + FORMATS + " but was '" + format + "'");
        }
        final String locationName;
        if ("online".equals(format)) {
            if (data.location() != null) {
                throw new IllegalArgumentException("an online conference must not have a location");
            }
            locationName = "online";
        } else {
            if (data.location() == null) {
                throw new IllegalArgumentException("location is required unless the format is 'online'");
            }
            require(data.location().city(), "location.city");
            require(data.location().country(), "location.country");
            locationName = Stream.of(data.location().city(), data.location().region(), data.location().country())
                    .filter(it -> it != null && !it.isBlank())
                    .map(String::strip)
                    .collect(java.util.stream.Collectors.joining(", "));
        }

        require(data.startDate(), "startDate");
        final var start = date(data.startDate(), true, "startDate");
        var end = ConferenceDates.last(data.startDate(), null);
        if (data.endDate() != null && !data.endDate().isBlank()) {
            if (ConferenceDates.isMonthOnly(data.startDate())) {
                throw new IllegalArgumentException("endDate needs a full startDate (yyyy-MM-dd), not a month");
            }
            end = date(data.endDate(), false, "endDate");
            if (end.isBefore(start)) {
                throw new IllegalArgumentException("endDate " + end + " is before startDate " + start);
            }
        }
        if (start.getYear() != year && end.getYear() != year) {
            throw new IllegalArgumentException("dates " + start + ".." + end + " do not belong in the " + year + " directory");
        }

        final var cfp = data.cfp();
        if (cfp != null) {
            if (cfp.link() != null && !cfp.link().isBlank()) {
                requireUrl(cfp.link(), "cfp.link");
            }
            final var opens = optionalDate(cfp.opens(), "cfp.opens");
            final var closes = optionalDate(cfp.closes(), "cfp.closes");
            if (opens != null && closes != null && closes.isBefore(opens)) {
                throw new IllegalArgumentException("cfp.closes " + closes + " is before cfp.opens " + opens);
            }
        }
        return locationName;
    }

    private static void require(final String value, final String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private static void requireUrl(final String value, final String field) {
        if (!HTTP_URL.matcher(value.strip()).matches()) {
            throw new IllegalArgumentException(field + " must be an http(s) URL but was '" + value + "'");
        }
    }

    private static java.time.LocalDate date(final String value, final boolean monthAllowed, final String field) {
        try {
            return ConferenceDates.parse(value, monthAllowed);
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException(field + ": " + e.getMessage(), e);
        }
    }

    private static java.time.LocalDate optionalDate(final String value, final String field) {
        return value == null || value.isBlank() ? null : date(value, false, field);
    }

    // --- model -> API record ---------------------------------------------------

    private Conference toConference(final ConferenceData data, final String locationName, final LocationCache locations) {
        final var cfp = data.cfp();
        final var end = ConferenceDates.last(data.startDate(), data.endDate());
        return new Conference(
                data.name().strip(),
                data.website().strip(),
                locationName,
                locations.resolve(locationName),
                "hybrid".equals(data.format()),
                ConferenceDates.display(data.startDate(), data.endDate()),
                data.startDate(),
                end.toString().substring(0, ConferenceDates.isMonthOnly(data.startDate()) ? 7 : 10),
                new Conference.CfP(
                        blank(cfp == null ? null : cfp.link()),
                        blank(cfp == null ? null : cfp.opens()),
                        blank(cfp == null ? null : cfp.closes()),
                        blank(cfp == null ? null : cfp.note())));
    }

    private static String blank(final String value) {
        return value == null ? "" : value.strip();
    }

    // --- helpers -------------------------------------------------------------

    private record Parsed(ConferenceData data, String locationName) {
    }

    @JsonModel
    record Address(String country, @JsonProperty("country_code") String countryCode) {
    }

    @JsonModel
    record GeoEntry(double lat, double lon, Address address,
                    @JsonProperty("display_name") String displayName) {
    }

    /** Geocoding cache + Nominatim lookup with retries, parsing JSON through JsonMapper. */
    private class LocationCache {
        private final Map<String, Coordinate> cache = new java.util.HashMap<>();
        private final Map<String, Coordinate> persisted = new java.util.HashMap<>();
        private final AtomicLong nextAllowedRequestNanos = new AtomicLong();
        private final long pacingIntervalNanos = requestIntervalMillis * 1_000_000L;
        private final java.lang.reflect.Type listOfGeoEntries = new Types.ParameterizedTypeImpl(List.class, GeoEntry.class);

        private LocationCache() {
            // Curated static seed is authoritative for well-known cities; the growing persisted cache
            // only supplements it (persisted first, then seed, so seed wins on a shared key).
            loadPersisted();
            cache.putAll(persisted);
            seedFromStaticResource();
        }

        Coordinate resolve(final String location) {
            if (location == null || location.isBlank()) {
                return new Coordinate(0, 0, "", "");
            }
            final var hit = cache.get(location);
            if (hit != null) {
                return hit;
            }
            final var found = find(location);
            cache.put(location, found);
            if (isUsable(found)) {
                persist(location, found);
            }
            return found;
        }

        private boolean isUsable(final Coordinate coordinate) {
            return coordinate.lat() != 0 || coordinate.lon() != 0;
        }

        private void seedFromStaticResource() {
            try (final var in = ConferenceReader.class.getResourceAsStream(STATIC_SEED_RESOURCE)) {
                if (in != null) {
                    final var props = new Properties();
                    // read as UTF-8 so accented city names (Málaga, São Paulo...) match exactly
                    props.load(new java.io.StringReader(new String(in.readAllBytes(), UTF_8)));
                    props.forEach((k, v) -> cache.put((String) k, parseCoordinate((String) v)));
                }
            } catch (final IOException e) {
                logger.warning(() -> "Cannot load static location seed '" + STATIC_SEED_RESOURCE + "': " + e.getMessage());
            }
        }

        private void loadPersisted() {
            if (persistedCachePath == null || !Files.isRegularFile(persistedCachePath)) {
                return;
            }
            try {
                final var props = new Properties();
                props.load(new java.io.StringReader(Files.readString(persistedCachePath, UTF_8)));
                props.forEach((k, v) -> persisted.put((String) k, parseCoordinate((String) v)));
            } catch (final IOException e) {
                logger.warning(() -> "Cannot load persisted location cache '" + persistedCachePath + "': " + e.getMessage());
            }
        }

        private void persist(final String name, final Coordinate coordinate) {
            persisted.put(name, coordinate);
            if (persistedCachePath == null) {
                return;
            }
            try {
                final var parent = persistedCachePath.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                final var props = new Properties();
                persisted.forEach((k, v) -> props.setProperty(k, coordinateToString(v)));
                try (final OutputStream out = Files.newOutputStream(persistedCachePath)) {
                    props.store(out, "Growing geocoding cache; safe to delete, the static seed is authoritative.");
                }
            } catch (final IOException e) {
                logger.warning(() -> "Cannot persist location cache '" + persistedCachePath + "': " + e.getMessage());
            }
        }

        private String coordinateToString(final Coordinate c) {
            return c.lat() + "," + c.lon() + "," + c.countryName() + "," + c.countryCode();
        }

        private Coordinate parseCoordinate(final String raw) {
            final var parts = raw.split(",", -1);
            try {
                return new Coordinate(
                        Double.parseDouble(parts[0]),
                        Double.parseDouble(parts[1]),
                        parts.length > 2 ? parts[2] : "",
                        parts.length > 3 ? parts[3] : "");
            } catch (final NumberFormatException e) {
                logger.warning(() -> "Ignoring malformed seeded location '" + raw + "'");
                return null;
            }
        }

        private Coordinate find(final String name) {
            final int coordinateStart = name.indexOf('(');
            if (coordinateStart > 0) {
                final int coordinateEnd = name.indexOf(')', coordinateStart + 1);
                final int sep = name.indexOf(',', coordinateStart);
                final var endCity = name.lastIndexOf(' ', coordinateStart);
                if (coordinateEnd > sep && sep > coordinateStart && endCity > coordinateStart) {
                    final var citySep = name.indexOf(',');
                    if (citySep > 0) {
                        return new Coordinate(
                                Double.parseDouble(name.substring(coordinateStart + 1, sep).strip()),
                                Double.parseDouble(name.substring(sep + 1, coordinateEnd).strip()),
                                name.substring(citySep + 1, endCity).strip(),
                                "");
                    }
                }
            }
            if ("online".equalsIgnoreCase(name)) {
                return new Coordinate(0, 0, "Online", "");
            }
            Coordinate result = null;
            for (int attempt = 1; attempt <= LOCATION_LOOKUP_ATTEMPTS && !Thread.currentThread().isInterrupted(); attempt++) {
                try {
                    return lookup(name);
                } catch (final RateLimitedException e) {
                    // Nominatim throttles shared IPs (CI runners in particular): back off and try again.
                    // `Retry-After` (seconds) is honored when the server sends it, else exponential backoff.
                    if (attempt >= LOCATION_LOOKUP_ATTEMPTS || Thread.currentThread().isInterrupted()) {
                        final int attemptAfterFailures = attempt;
                        logger.warning(() -> "Lookup of '" + name + "' failed after " + attemptAfterFailures +
                                " attempt(s) (rate-limited), using empty coordinates: " + e.getMessage());
                        break;
                    }
                    final long retryIn = Math.min(attempt * requestIntervalMillis, MAX_BACKOFF_MILLIS);
                    final long waitMillis = Math.max(e.retryAfterSeconds() * 1_000L, retryIn);
                    sleepQuietly(Math.max(waitMillis - requestIntervalMillis, 1L));
                } catch (final IOException | InterruptedException e) {
                    if (Thread.currentThread().isInterrupted()) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    if (attempt >= LOCATION_LOOKUP_ATTEMPTS) {
                        logger.warning(() -> "Lookup of '" + name + "' failed, using empty coordinates: " + e.getMessage());
                        break;
                    }
                    sleepQuietly(Math.min(attempt * requestIntervalMillis, MAX_BACKOFF_MILLIS));
                } catch (final RuntimeException e) {
                    logger.warning(() -> "Lookup of '" + name + "' failed, using empty coordinates: " + e.getMessage());
                    break;
                }
            }
            return result == null ? new Coordinate(0, 0, name, "") : result;
        }

        private void sleepQuietly(final long millis) {
            try {
                Thread.sleep(millis);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        private Coordinate lookup(final String name) throws IOException, InterruptedException {
            final var uri = URI.create("https://nominatim.openstreetmap.org/search?" +
                    "q=" + URLEncoder.encode(name, UTF_8) + "&format=jsonv2&addressdetails=1&limit=1");
            awaitPacingSlot();
            final var response = client().send(
                    HttpRequest.newBuilder().GET().uri(uri)
                            .timeout(Duration.ofMinutes(5))
                            .header("User-Agent", "javaconferences.org-site-generator/2.0 (+https://github.com/javaconferences/javaconferences.github.io)")
                            .header("accept-language", "en-EN,en")
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 429) {
                // Too Many Requests: public Nominatim throttles shared IPs; retryable with backoff.
                final var retryAfter = response.headers().firstValue("Retry-After")
                        .flatMap(this::parseSeconds)
                        .orElse(0L);
                throw new RateLimitedException(name, retryAfter);
            }
            if (response.statusCode() != 200) {
                throw new IllegalArgumentException("Invalid response for '" + name + "': " + response.statusCode());
            }
            return parseNominatim(name, response.body());
        }

        /** Serializes the whole batch through the public one-request-per-<em>N</em>-seconds limit. */
        private void awaitPacingSlot() throws InterruptedException {
            final var now = System.nanoTime();
            final var next = nextAllowedRequestNanos.get();
            final var waitNanos = next - now;
            if (waitNanos > 0) {
                final long waitMillis = (waitNanos / 1_000_000L) + 1L;
                Thread.sleep(waitMillis);
            }
            // Reserve the next slot relative to the *actual* request time if we were late, else from `now`.
            // Using max(now, next) + interval keeps spacing honest even after a long backoff sleep.
            nextAllowedRequestNanos.set(Math.max(now, System.nanoTime()) + pacingIntervalNanos);
        }

        private Optional<Long> parseSeconds(final String raw) {
            try {
                return Optional.of(Long.parseLong(raw.strip()));
            } catch (final NumberFormatException e) {
                return Optional.empty();
            }
        }

        private Coordinate parseNominatim(final String name, final String jsonBody) {
            final List<GeoEntry> results;
            try {
                results = json.fromBytes(listOfGeoEntries, jsonBody.getBytes(UTF_8));
            } catch (final IllegalStateException illegalStateException) {
                // Nominatim may answer with an empty/commented array or a non-array error body
                throw new IllegalArgumentException("Unparseable geocoding response for '" + name + "'", illegalStateException);
            }
            if (results.isEmpty()) {
                throw new IllegalArgumentException("No location found for '" + name + "'");
            }
            final var entry = results.get(0);
            final var address = entry.address();
            var country = address == null ? "" : address.country();
            if (country == null || country.isBlank()) {
                country = fallbackCountry(entry.displayName());
            }
            final var code = address == null ? "" : address.countryCode();
            return new Coordinate(entry.lat(), entry.lon(), country == null ? "" : country, code == null ? "" : code);
        }

        private String fallbackCountry(final String displayName) {
            if (displayName == null || displayName.isBlank()) {
                return "";
            }
            final var segments = displayName.split(",");
            return segments[segments.length - 1].strip();
        }
    }

    /** Nominatim answered with HTTP 429 (Too Many Requests); retryable with backoff. */
    private static final class RateLimitedException extends IOException {
        private final long retryAfterSeconds;

        private RateLimitedException(final String name, final long retryAfterSeconds) {
            super("Invalid response for '" + name + "': 429");
            this.retryAfterSeconds = retryAfterSeconds;
        }

        private long retryAfterSeconds() {
            return retryAfterSeconds;
        }
    }
}