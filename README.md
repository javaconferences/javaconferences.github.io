# Java Conferences

A community-maintained list of Java conferences, with their dates, locations and calls for papers.

**Live site: <https://javaconferences.org>**

The site shows the current and next year, with an archive of previous years (back to 2023), a searchable and filterable table, a map, and a JSON API. It is generated from the files in [`data/`](data), published to GitHub Pages on every push to `main`, and rebuilt daily so CFP deadlines flip from open to closed on time.

## Missing a conference, or something to fix?

Send a pull request: add or edit one file under [`data/`](data), as described below. That is the only thing you need to touch.

## The data

Every conference edition is **one JSON file**, in the directory of the year it takes place:

```
data/
  2026/
    jfokus.json
    devnexus.json
    ...
  2027/
    jfokus.json
    ...
```

Name the file after the conference in lower-case kebab-case (`voxxed-days-zurich.json`). The same conference has one file per year, so `jfokus.json` exists in several year directories.

### Example

```json
{
  "name": "Jfokus",
  "website": "https://www.jfokus.se/",
  "format": "in-person",
  "location": {
    "city": "Stockholm",
    "country": "Sweden"
  },
  "startDate": "2027-02-08",
  "endDate": "2027-02-10",
  "cfp": {
    "link": "https://sessionize.com/jfokus-2027/",
    "closes": "2026-09-30"
  }
}
```

### Fields

| Field | Required | Description |
|---|---|---|
| `name` | yes | Conference name. |
| `website` | yes | Official website (`http(s)` URL). |
| `format` | no | `in-person` (default), `hybrid` or `online`. |
| `location.city` | yes, unless `online` | Venue city. |
| `location.region` | no | State or province, e.g. `CA`. |
| `location.country` | yes, unless `online` | Venue country. |
| `startDate` | yes | First day, `yyyy-MM-dd`. Use `yyyy-MM` if only the month is known. |
| `endDate` | no | Last day, `yyyy-MM-dd`. Leave out for a single-day conference. |
| `cfp.link` | no | Where to submit a talk. |
| `cfp.opens` | no | Day the CFP opens, `yyyy-MM-dd`. |
| `cfp.closes` | no | Last day to submit, `yyyy-MM-dd`. |
| `cfp.note` | no | Free text, e.g. `Unconference, no CFP` or `By invitation`. |

An online conference has no `location`: set `"format": "online"` instead.

Leave out `cfp` when there is nothing to report. **Never write whether a CFP is open or closed.** The build derives it from `cfp.closes` (a CFP closing within 30 days is shown as "Closes soon"). Without a `closes` date, a CFP with a link counts as open until the conference is over.

The dates must fit the directory: a file in `data/2027/` has to start or end in 2027.

### Validation and schema

The build validates every file and fails with the path and reason of **each** invalid file, for example `data/2027/jfokus.json: endDate 2027-02-01 is before startDate 2027-02-08`.

The JSON Schema of the format is generated from the Java model ([`ConferenceData`](src/main/java/org/javaconference/generator/ConferenceData.java)) at build time, together with the schema of the API, in `target/classes/META-INF/fusion/json/schemas.json`.

## JSON API

The generated site exposes the data as JSON (documented with OpenAPI at <https://javaconferences.org/api/>):

| URL | Content |
|---|---|
| [`/conferences.json`](https://javaconferences.org/conferences.json) | Current and next year (legacy location of `latest.json`) |
| [`/api/conferences/latest.json`](https://javaconferences.org/api/conferences/latest.json) | Current and next year |
| `/api/conferences/{year}.json` | One year |
| `/api/conferences/country/{CODE}.json` | One country (ISO 3166-1 alpha-2, upper case), all years |

Each conference has `name`, `link`, `locationName`, `coordinates`, `hybrid`, `date` (human-readable), `startDate`, `endDate` and `cfp` (`link`, `startDate`, `endDate`, `note`). Dates are ISO-8601.

The [JavaConf MCP Server](https://github.com/bmvermeer/javaconfmcp) makes the list available to AI assistants and agents.

## Building the site

The generator is a small Java application built on [Yupiik Fusion](https://github.com/yupiik/fusion). It needs **JDK 25 or later** and **Maven**.

```bash
./build.sh                         # generates the site into target/pages
python3 -m http.server -d target/pages   # optional: preview it on http://localhost:8000
mvn test                           # unit tests, including a check of every file in data/
```

`./build.sh` runs `mvn clean process-classes -Dcommand=site`, then checks that the key output files exist.

Venues are placed on the map by geocoding `location` with [Nominatim](https://nominatim.org/). Well-known cities are resolved offline from [`locations.properties`](src/main/resources/locations.properties), new ones are looked up once and cached in `locations-cache.properties`. A weekly workflow refreshes that cache (`mvn clean process-classes -Dcommand=refresh-locations`).

### Project layout

| Path | Content |
|---|---|
| `data/YYYY/*.json` | The conferences: the source of truth |
| `src/main/java/org/javaconference/generator` | Reader and validator of the data, site and API generator |
| `src/main/resources/templates/base.html` | Page template, styles and filter script |
| `src/main/resources/locations.properties` | Offline geocoding seed |
| `.github/workflows` | GitHub Pages deployment (on push and daily) and geocoding cache refresh |

## More conferences, speakers and communities

- Looking for Java Champions to speak at your conference? See the [list of Java Champions](https://github.com/aalmiray/java-champions).
- No open CFP, or the dates and locations don't work for you? Submit a talk to a [Java User Group](https://dev.java/community/jugs/).
- More conference lists: [foojay](https://foojay.io/calendar/), [Developers Conferences Agenda](https://github.com/scraly/developers-conferences-agenda), [Conference Tracker](https://milendyankov.com/ConferenceTracker), [Jonatan's Twitter Conference List](https://twitter.com/i/lists/1403961712068366337).

## License

[CC0 1.0 Universal](LICENSE).
