package com.locadrive.flotte.service;

import com.locadrive.flotte.exception.InvalidFlotteRequestException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;

/**
 * Parses and validates ISO-8601 rental dates and GPS telemetry timestamps.
 */
public final class DateTimeParser {

    private DateTimeParser() {
    }

    public record DateRange(Instant start, Instant end) {
    }

    /**
     * Parses rental start and end strings (ISO-8601 instant, offset datetime, local datetime, or date)
     * and validates that {@code start < end}.
     */
    public static DateRange parseAndValidateRange(String dateDebutRaw, String dateFinRaw) {
        Instant start = parseRentalDateTime(dateDebutRaw, "dateDebut");
        Instant end = parseRentalDateTime(dateFinRaw, "dateFin");
        if (!start.isBefore(end)) {
            throw new InvalidFlotteRequestException(
                    "Plage de dates invalide : dateDebut (" + dateDebutRaw
                            + ") doit etre strictement anterieure a dateFin (" + dateFinRaw + ")");
        }
        return new DateRange(start, end);
    }

    /**
     * Parses a single rental date/datetime string into an {@link Instant}.
     * Local dates (e.g. {@code 2026-12-10}) are interpreted at start of day UTC.
     */
    public static Instant parseRentalDateTime(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new InvalidFlotteRequestException("Le champ " + fieldName + " est obligatoire");
        }
        String trimmed = value.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            // Try other standard ISO-8601 forms.
        }
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ignored) {
            // Try local date/time forms.
        }
        try {
            return LocalDateTime.parse(trimmed).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) {
            // Try date-only form.
        }
        try {
            return LocalDate.parse(trimmed).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException ex) {
            throw new InvalidFlotteRequestException(
                    "Format de date invalide pour " + fieldName + " : '" + value
                            + "' (attendu ISO-8601, ex. 2026-12-10 ou 2026-12-10T10:00:00Z)",
                    ex);
        }
    }

    /**
     * Parses an ISO-8601 GPS telemetry timestamp (instant or offset datetime).
     */
    public static Instant parseTelemetryTimestamp(String timestampRaw) {
        if (timestampRaw == null || timestampRaw.isBlank()) {
            throw new InvalidFlotteRequestException("Le timestamp GPS est obligatoire");
        }
        String trimmed = timestampRaw.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            // Fallback to OffsetDateTime.
        }
        try {
            return OffsetDateTime.parse(trimmed).toInstant();
        } catch (DateTimeParseException ex) {
            throw new InvalidFlotteRequestException(
                    "Format de timestamp GPS invalide : '" + timestampRaw + "' (attendu ISO-8601)",
                    ex);
        }
    }
}
