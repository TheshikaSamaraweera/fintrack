package com.fintrack.shared;

import java.time.Instant;

/**
 * Implemented by clocks that can be moved (local demo seeding and tests only). Production uses the
 * system clock, which does not implement this.
 */
public interface TimeTravel {

    void travelTo(Instant instant);

    /** Back to the time before the first {@link #travelTo}. */
    void returnToPresent();
}
