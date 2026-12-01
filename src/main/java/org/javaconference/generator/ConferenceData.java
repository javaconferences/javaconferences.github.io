package org.javaconference.generator;

import io.yupiik.fusion.framework.build.api.configuration.Property;
import io.yupiik.fusion.framework.build.api.json.JsonModel;

/**
 * Source format of one conference edition: the content of a single {@code data/YYYY/<name>.json} file.
 *
 * <p>This is the contribution format (what a human writes), as opposed to {@link Conference} which is the
 * published API model. Its JSON-Schema is generated at build time with every other {@code @JsonModel}
 * in {@code target/classes/META-INF/fusion/json/schemas.json}.
 *
 * <p>All dates are ISO-8601. Fields are plain strings so the reader can report precise, file-specific
 * validation errors instead of a generic parsing failure.
 */
@JsonModel
public record ConferenceData(
        @Property(documentation = "Conference name, as shown on the site (required).") String name,
        @Property(documentation = "Official conference website, http(s) URL (required).") String website,
        @Property(documentation = "Attendance format: 'in-person' (default), 'hybrid' or 'online'.") String format,
        @Property(documentation = "Venue. Required unless the format is 'online'.") Location location,
        @Property(documentation = "First day of the edition: yyyy-MM-dd, or yyyy-MM when only the month is known (required).") String startDate,
        @Property(documentation = "Last day of the edition, yyyy-MM-dd. Omit for a single-day conference.") String endDate,
        @Property(documentation = "Call for papers. Omit when there is nothing to report.") CallForPapers cfp) {

    /** Venue of an edition. {@code region} is the optional state/province (e.g. {@code CA}). */
    @JsonModel
    public record Location(
            @Property(documentation = "Venue city (required).") String city,
            @Property(documentation = "Optional state or province, e.g. 'CA'.") String region,
            @Property(documentation = "Venue country (required).") String country) {
    }

    /**
     * Call-for-papers details. Whether the CFP is open or closed is never stored: it is derived from
     * {@code closes} at build time.
     */
    @JsonModel
    public record CallForPapers(
            @Property(documentation = "Submission page, http(s) URL.") String link,
            @Property(documentation = "Date the CFP opens, yyyy-MM-dd.") String opens,
            @Property(documentation = "Last day to submit, yyyy-MM-dd.") String closes,
            @Property(documentation = "Free text, e.g. 'Unconference, no CFP' or 'By invitation'.") String note) {
    }
}
