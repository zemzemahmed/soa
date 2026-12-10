package com.locadrive.flotte.service;

import com.locadrive.flotte.exception.InvalidFlotteRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DateTimeParserTest {

    @Test
    void shouldParseIsoDateRange() {
        DateTimeParser.DateRange range = DateTimeParser.parseAndValidateRange("2026-12-10", "2026-12-15");
        assertEquals(Instant.parse("2026-12-10T00:00:00Z"), range.start());
        assertEquals(Instant.parse("2026-12-15T00:00:00Z"), range.end());
    }

    @Test
    void shouldParseIsoInstantAndOffsetDateTime() {
        DateTimeParser.DateRange range = DateTimeParser.parseAndValidateRange(
                "2026-12-10T09:00:00+01:00",
                "2026-12-10T18:00:00Z");
        assertEquals(Instant.parse("2026-12-10T08:00:00Z"), range.start());
        assertEquals(Instant.parse("2026-12-10T18:00:00Z"), range.end());
    }

    @Test
    void shouldRejectEqualOrReversedDates() {
        assertThrows(InvalidFlotteRequestException.class,
                () -> DateTimeParser.parseAndValidateRange("2026-12-10", "2026-12-10"));
        assertThrows(InvalidFlotteRequestException.class,
                () -> DateTimeParser.parseAndValidateRange("2026-12-15", "2026-12-10"));
    }

    @Test
    void shouldRejectBlankOrMalformedDate() {
        assertThrows(InvalidFlotteRequestException.class,
                () -> DateTimeParser.parseAndValidateRange(" ", "2026-12-12"));
        assertThrows(InvalidFlotteRequestException.class,
                () -> DateTimeParser.parseAndValidateRange("10/12/2026", "2026-12-12"));
    }

    @Test
    void shouldValidateTelemetryTimestamp() {
        Instant parsed = DateTimeParser.parseTelemetryTimestamp("2026-12-06T12:00:00Z");
        assertEquals(Instant.parse("2026-12-06T12:00:00Z"), parsed);

        assertThrows(InvalidFlotteRequestException.class,
                () -> DateTimeParser.parseTelemetryTimestamp("invalid-ts"));
    }
}
