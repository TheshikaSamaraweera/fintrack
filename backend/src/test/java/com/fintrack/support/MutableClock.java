package com.fintrack.support;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A controllable clock for tests. Reset it in @BeforeEach. */
public class MutableClock extends Clock implements com.fintrack.shared.TimeTravel {

    private volatile Instant now;
    private volatile Instant beforeTravel;

    public MutableClock(Instant start) {
        this.now = start;
    }

    public void set(Instant instant) {
        this.now = instant;
        this.beforeTravel = null;
    }

    @Override
    public void travelTo(Instant instant) {
        if (beforeTravel == null) {
            beforeTravel = now;
        }
        now = instant;
    }

    @Override
    public void returnToPresent() {
        if (beforeTravel != null) {
            now = beforeTravel;
            beforeTravel = null;
        }
    }

    public void advance(Duration duration) {
        this.now = now.plus(duration);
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
        return now;
    }
}
