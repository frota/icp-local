package io.github.frota.pkilocal.ui.datetime;

import org.junit.jupiter.api.Test;
import java.time.*;
import static org.junit.jupiter.api.Assertions.*;

class ValidityDurationTest {

    @Test
    void appliesAllUnitsAndClampsLeapDaysAndMonthEnds() {
        Instant leapDay = Instant.parse("2024-02-29T12:34:56Z");
        assertEquals(Instant.parse("2025-02-28T12:34:56Z"), new ValidityDuration(1, ValidityDuration.Unit.YEARS).applyTo(leapDay));
        assertEquals(Instant.parse("2024-02-29T12:34:56Z"),
                new ValidityDuration(1, ValidityDuration.Unit.MONTHS).applyTo(Instant.parse("2024-01-31T12:34:56Z")));
        assertEquals(Instant.parse("2024-03-14T12:34:56Z"), new ValidityDuration(2, ValidityDuration.Unit.WEEKS).applyTo(leapDay));
        assertEquals(Instant.parse("2024-03-01T12:34:56Z"), new ValidityDuration(1, ValidityDuration.Unit.DAYS).applyTo(leapDay));
    }

    @Test
    void usesUtcAcrossDstTransitions() {
        ZoneId zone = ZoneId.of("America/New_York");
        Instant start = ZonedDateTime.of(2026, 3, 7, 12, 0, 0, 0, zone).toInstant();
        Instant end = new ValidityDuration(1, ValidityDuration.Unit.DAYS).applyTo(start);
        assertEquals(Duration.ofHours(24), Duration.between(start, end));
        assertEquals(13, end.atZone(zone).getHour());
    }

    @Test
    void validatesLimitsAndRejectsOutOfRangeResults() {
        for (var unit : ValidityDuration.Unit.values()) {
            assertThrows(IllegalArgumentException.class, () -> new ValidityDuration(0, unit));
            assertThrows(IllegalArgumentException.class, () -> new ValidityDuration(unit.maximum() + 1, unit));
            assertDoesNotThrow(() -> new ValidityDuration(unit.maximum(), unit));
        }
        assertThrows(IllegalArgumentException.class, () -> new ValidityDuration(1, null));
        assertThrows(IllegalArgumentException.class, () -> new ValidityDuration(1, ValidityDuration.Unit.DAYS).applyTo(Instant.parse("9999-12-31T12:00:00Z")));
        assertThrows(IllegalArgumentException.class, () -> ValidityDuration.validate(Instant.parse("1949-12-31T23:59:59Z"), ZoneOffset.UTC));
        assertThrows(IllegalArgumentException.class, () -> ValidityDuration.validate(Instant.parse("9999-12-31T23:59:59Z"), ZoneOffset.ofHours(1)));
        assertThrows(IllegalArgumentException.class, () -> ValidityDuration.validate(Instant.MAX, ZoneOffset.UTC));
        assertEquals(Instant.parse("1950-01-01T00:00:00Z"), ValidityDuration.validate(Instant.parse("1950-01-01T00:00:00.999Z"), ZoneOffset.UTC));
    }

    @Test
    void rejectsNonexistentTimesAndPreservesOverlapOffset() {
        ZoneId zone = ZoneId.of("America/New_York");
        assertThrows(IllegalArgumentException.class, () -> ValidityDuration.resolve(LocalDateTime.of(2026, 3, 8, 2, 30), zone, ZoneOffset.ofHours(-5)));
        LocalDateTime overlap = LocalDateTime.of(2026, 11, 1, 1, 30);
        assertEquals(Instant.parse("2026-11-01T06:30:00Z"), ValidityDuration.resolve(overlap, zone, ZoneOffset.ofHours(-5)));
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), ValidityDuration.resolve(overlap, zone, ZoneOffset.ofHours(-4)));
    }

}
