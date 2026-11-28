package com.fintrack.profile;

import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What other modules may ask the profile module. */
public interface ProfileApi {

    /** The user's IANA time zone, or empty if the user hasn't completed onboarding. */
    Optional<ZoneId> timeZoneOf(UUID userId);

    Optional<DayOfWeek> weekStartOf(UUID userId);

    /** IDs of all users that completed onboarding (used by the hourly job tick). */
    List<UUID> onboardedUserIds();
}
