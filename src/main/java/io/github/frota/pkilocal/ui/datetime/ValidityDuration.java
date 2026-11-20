package io.github.frota.pkilocal.ui.datetime;

import java.time.*;
import java.time.temporal.ChronoUnit;
import static io.github.frota.pkilocal.ui.Messages.text;

/** Calendar arithmetic in UTC, independent of display timezone and DST changes. */
public record ValidityDuration(int amount, Unit unit) {

    public enum Unit {
        YEARS(100, ChronoUnit.YEARS), MONTHS(12, ChronoUnit.MONTHS),
        WEEKS(52, ChronoUnit.WEEKS), DAYS(365, ChronoUnit.DAYS);

        private final int maximum;
        private final ChronoUnit chronoUnit;

        Unit(int maximum, ChronoUnit chronoUnit) {
            this.maximum = maximum;
            this.chronoUnit = chronoUnit;
        }

        public int maximum() {
            return maximum;
        }

        @Override
        public String toString() {
            return text("date.unit." + name());
        }
    }

    public ValidityDuration {
        if (unit == null || amount < 1 || amount > unit.maximum())
            throw new IllegalArgumentException("date.error.duration");
    }

    public Instant applyTo(Instant start) {
        try {
            Instant end = start.atOffset(ZoneOffset.UTC).plus(amount, unit.chronoUnit).toInstant();
            validate(end, ZoneOffset.UTC);
            return end;
        } catch (DateTimeException | ArithmeticException ex) {
            throw new IllegalArgumentException("date.error.range", ex);
        }
    }

    public static Instant validate(Instant value, ZoneId zone) {
        if (value == null)
            throw new IllegalArgumentException("date.error.range");

        try {
            int utcYear = value.atOffset(ZoneOffset.UTC).getYear();
            int localYear = value.atZone(zone).getYear();
            if (utcYear < 1950 || utcYear > 9999 || localYear < 1950 || localYear > 9999)
                throw new IllegalArgumentException("date.error.range");

            return value.truncatedTo(ChronoUnit.SECONDS);
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("date.error.range", ex);
        }
    }

    public static Instant resolve(LocalDateTime date, ZoneId zone, ZoneOffset preferred) {
        var offsets = zone.getRules().getValidOffsets(date);
        if (offsets.isEmpty())
            throw new IllegalArgumentException("date.error.gap");

        // Preserve the original offset when reopening a time in a DST overlap
        ZoneOffset offset = offsets.contains(preferred) ? preferred : offsets.get(0);
        return validate(date.toInstant(offset), zone);
    }

}
