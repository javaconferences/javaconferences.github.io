package org.javaconference.generator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reading and validating the {@code data/YYYY/*.json} files. */
class ConferenceDataTest {
    @TempDir
    Path tmp;

    private static final String VALID = """
            {
              "name": "Test Conf",
              "website": "https://example.org",
              "location": { "city": "Brussels", "country": "Belgium" },
              "startDate": "2026-05-04",
              "endDate": "2026-05-06",
              "cfp": { "link": "https://example.org/cfp", "closes": "2026-01-31" }
            }
            """;

    private ConferenceReader reader() {
        // Brussels is in the curated seed, so nothing here may reach the network.
        return new ConferenceReader(ConferenceReaderTest.dataMapper(), ConferenceReaderTest.stubClient(), 0L, tmp.resolve("cache.properties"));
    }

    private void write(final String relative, final String content) throws IOException {
        final var file = tmp.resolve("data").resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    private String invalid(final String json) throws IOException {
        write("2026/bad.json", json);
        try (final var reader = reader()) {
            return assertThrows(IllegalArgumentException.class, () -> reader.read(tmp.resolve("data"))).getMessage();
        }
    }

    @Test
    void readsAFullyDescribedConference() throws Exception {
        write("2026/test-conf.json", VALID);
        try (final var reader = reader()) {
            final var c = reader.read(tmp.resolve("data")).get(2026).get(0);
            assertEquals("Test Conf", c.name());
            assertEquals("https://example.org", c.link());
            assertEquals("Brussels, Belgium", c.locationName());
            assertEquals("Belgium", c.coordinates().countryName());
            assertFalse(c.hybrid());
            assertEquals("4-6 May 2026", c.date());
            assertEquals("2026-05-04", c.startDate());
            assertEquals("2026-05-06", c.endDate());
            assertEquals("https://example.org/cfp", c.cfp().link());
            assertEquals("2026-01-31", c.cfp().endDate());
            assertEquals("", c.cfp().note());
        }
    }

    @Test
    void optionalFieldsDefaultSensibly() throws Exception {
        write("2026/test-conf.json", """
                { "name": "One Day", "website": "https://example.org",
                  "location": { "city": "Brussels", "region": "BE", "country": "Belgium" }, "startDate": "2026-05-04" }
                """);
        // the region makes this a location the seed does not know: resolve it offline through the persisted cache
        Files.writeString(tmp.resolve("cache.properties"), "Brussels\\,\\ BE\\,\\ Belgium=50.85,4.35,Belgium,be\n");
        try (final var reader = reader()) {
            final var c = reader.read(tmp.resolve("data")).get(2026).get(0);
            assertEquals("Brussels, BE, Belgium", c.locationName());
            assertEquals("4 May 2026", c.date());
            assertEquals("2026-05-04", c.endDate(), "a single-day edition ends on its start date");
            assertEquals("", c.cfp().link());
            assertEquals("", c.cfp().endDate());
        }
    }

    @Test
    void onlineAndHybridFormats() throws Exception {
        write("2026/web.json", """
                { "name": "Web", "website": "https://example.org", "format": "online", "startDate": "2026-03-01" }
                """);
        write("2026/mix.json", """
                { "name": "Mix", "website": "https://example.org", "format": "hybrid",
                  "location": { "city": "Brussels", "country": "Belgium" }, "startDate": "2026-04-01" }
                """);
        try (final var reader = reader()) {
            final var list = reader.read(tmp.resolve("data")).get(2026);
            assertEquals(2, list.size());
            assertEquals("Web", list.get(0).name()); // sorted by start date
            assertEquals("online", list.get(0).locationName());
            assertTrue(list.get(0).coordinates().isOnline());
            assertFalse(list.get(0).hybrid());
            assertTrue(list.get(1).hybrid());
        }
    }

    @Test
    void yearsAreSortedAndConferencesAreOrderedByDateThenName() throws Exception {
        write("2027/b.json", VALID.replace("2026-05-04", "2027-05-04").replace("2026-05-06", "2027-05-06").replace("2026-01-31", "2026-12-31").replace("Test Conf", "B"));
        write("2026/z.json", VALID.replace("Test Conf", "Z"));
        write("2026/a.json", VALID.replace("Test Conf", "a"));
        write("2026/early.json", VALID.replace("Test Conf", "Early").replace("2026-05-04", "2026-01-04").replace("2026-05-06", "2026-01-05"));
        try (final var reader = reader()) {
            final var read = reader.read(tmp.resolve("data"));
            assertEquals(java.util.List.of(2026, 2027), java.util.List.copyOf(read.keySet()));
            assertEquals(java.util.List.of("Early", "a", "Z"), read.get(2026).stream().map(Conference::name).toList());
        }
    }

    @Test
    void ignoresNonJsonFiles() throws Exception {
        write("2026/test-conf.json", VALID);
        write("2026/notes.txt", "not a conference");
        try (final var reader = reader()) {
            assertEquals(1, reader.read(tmp.resolve("data")).get(2026).size());
        }
    }

    @Test
    void reportsEveryInvalidFileWithItsPath() throws Exception {
        write("2026/one.json", VALID.replace("https://example.org\"", "ftp://example.org\""));
        write("2026/two.json", "{ not json");
        write("abc/three.json", VALID);
        try (final var reader = reader()) {
            final var message = assertThrows(IllegalArgumentException.class, () -> reader.read(tmp.resolve("data"))).getMessage();
            assertTrue(message.startsWith("3 invalid data file(s)"), message);
            assertTrue(message.contains("one.json: website must be an http(s) URL"), message);
            assertTrue(message.contains("two.json: not a valid conference JSON document"), message);
            assertTrue(message.contains("abc: directory name must be a 4-digit year"), message);
        }
    }

    @Test
    void validatesRequiredFields() throws Exception {
        assertTrue(invalid(VALID.replace("\"name\": \"Test Conf\",", "")).contains("name is required"));
        assertTrue(invalid(VALID.replace("\"startDate\": \"2026-05-04\",", "")).contains("startDate is required"));
        assertTrue(invalid(VALID.replace("\"city\": \"Brussels\", ", "")).contains("location.city is required"));
        assertTrue(invalid(VALID.replace("\"location\": { \"city\": \"Brussels\", \"country\": \"Belgium\" },", ""))
                .contains("location is required unless the format is 'online'"));
    }

    @Test
    void validatesFormatAndLocationConsistency() throws Exception {
        assertTrue(invalid(VALID.replace("\"website\"", "\"format\": \"virtual\", \"website\"")).contains("format must be one of"));
        assertTrue(invalid(VALID.replace("\"website\"", "\"format\": \"online\", \"website\"")).contains("must not have a location"));
    }

    @Test
    void validatesDates() throws Exception {
        assertTrue(invalid(VALID.replace("2026-05-04", "04/05/2026")).contains("startDate: '04/05/2026' is not a valid date"));
        assertTrue(invalid(VALID.replace("2026-05-06", "2026-05-01")).contains("endDate 2026-05-01 is before startDate 2026-05-04"));
        assertTrue(invalid(VALID.replace("\"startDate\": \"2026-05-04\"", "\"startDate\": \"2026-05\"")).contains("endDate needs a full startDate"));
        assertTrue(invalid(VALID.replace("2026-01-31", "31-01-2026")).contains("cfp.closes: '31-01-2026' is not a valid date"));
        assertTrue(invalid(VALID.replace("\"closes\"", "\"opens\": \"2026-02-01\", \"closes\"")).contains("cfp.closes 2026-01-31 is before cfp.opens 2026-02-01"));
    }

    @Test
    void rejectsAFileInTheWrongYearDirectory() throws Exception {
        write("2025/test-conf.json", VALID);
        try (final var reader = reader()) {
            final var message = assertThrows(IllegalArgumentException.class, () -> reader.read(tmp.resolve("data"))).getMessage();
            assertTrue(message.contains("do not belong in the 2025 directory"), message);
        }
    }

    @Test
    void acceptsAnEditionSpanningTheNewYearInEitherDirectory() throws Exception {
        final var json = VALID.replace("2026-05-04", "2026-12-30").replace("2026-05-06", "2027-01-02");
        write("2026/test-conf.json", json);
        write("2027/test-conf.json", json);
        try (final var reader = reader()) {
            assertEquals("30 December 2026 - 2 January 2027", reader.read(tmp.resolve("data")).get(2026).get(0).date());
        }
    }

    @Test
    void missingDataDirectoryIsReported() throws Exception {
        try (final var reader = reader()) {
            assertTrue(assertThrows(IllegalArgumentException.class, () -> reader.read(tmp.resolve("nope"))).getMessage()
                    .contains("Data directory not found"));
        }
    }

    /**
     * Guards the committed data: every file under {@code data/} must be valid, and named after its
     * conference in lower-case kebab-case. Geocoding is answered from a throwaway cache so the test never
     * touches the network.
     */
    @Test
    void committedDataFilesAreValid() throws Exception {
        final var dataDir = Path.of("data");
        final var names = new java.util.ArrayList<String>();
        try (final Stream<Path> files = Files.walk(dataDir)) {
            files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                names.add(f.getFileName().toString());
                assertTrue(f.getFileName().toString().matches("[a-z0-9]+(-[a-z0-9]+)*\\.json"),
                        f + ": file names must be lower-case kebab-case");
            });
        }
        assertFalse(names.isEmpty(), "no data file found in " + dataDir.toAbsolutePath());

        final var cache = new java.util.Properties();
        try (final var in = ConferenceReader.class.getResourceAsStream("/locations.properties")) {
            // known cities come from the seed; anything else is answered by a generic placeholder below
            cache.load(new java.io.StringReader(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
        }
        final var cacheFile = tmp.resolve("all-locations.properties");
        final var all = new java.util.Properties();
        all.putAll(cache);
        // pre-resolve every location used by the data so no live lookup can happen
        try (final Stream<Path> files = Files.walk(dataDir)) {
            for (final var f : files.filter(it -> it.toString().endsWith(".json")).toList()) {
                final var data = ConferenceReaderTest.dataMapper().fromBytes(ConferenceData.class, Files.readAllBytes(f));
                if (data.location() != null) {
                    final var key = java.util.stream.Stream.of(data.location().city(), data.location().region(), data.location().country())
                            .filter(it -> it != null && !it.isBlank()).collect(java.util.stream.Collectors.joining(", "));
                    all.putIfAbsent(key, "1,1,Testland,tl");
                }
            }
        }
        try (final var out = Files.newBufferedWriter(cacheFile)) {
            all.store(out, "test");
        }
        final var client = ConferenceReaderTest.stubClient();
        try (final var reader = new ConferenceReader(ConferenceReaderTest.dataMapper(), client, 0L, cacheFile)) {
            final var read = reader.read(dataDir);
            assertEquals(names.size(), read.values().stream().mapToInt(java.util.List::size).sum());
        }
        assertEquals(0, client.requests());
    }
}
