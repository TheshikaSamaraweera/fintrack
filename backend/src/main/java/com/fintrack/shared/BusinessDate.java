package com.fintrack.shared;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * The calendar date in the user's time zone on which something happened.
 * Never derive dates from the server's default time zone.
 */
public record BusinessDate(LocalDate value) implements Comparable<BusinessDate> {

    public BusinessDate {
        Objects.requireNonNull(value, "value");
    }

    public static BusinessDate of(Instant instant, ZoneId zone) {
        return new BusinessDate(LocalDate.ofInstant(instant, zone));
    }

    public static BusinessDate today(Clock clock, ZoneId zone) {
        return of(clock.instant(), zone);
    }

    @Override
    public int compareTo(BusinessDate other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
