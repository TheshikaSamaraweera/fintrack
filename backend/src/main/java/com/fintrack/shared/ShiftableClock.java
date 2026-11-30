package com.fintrack.shared;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** The system clock plus an adjustable offset. Used only by the {@code local} profile (demo seeding). */
public final class ShiftableClock extends Clock implements TimeTravel {

    private final Clock base;
    private volatile Duration offset = Duration.ZERO;

    public ShiftableClock(Clock base) {
        this.base = base;
    }

    @Override
    public void travelTo(Instant instant) {
        offset = Duration.between(base.instant(), instant);
    }

    @Override
    public void returnToPresent() {
        offset = Duration.ZERO;
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return base.instant().plus(offset);
    }
}
