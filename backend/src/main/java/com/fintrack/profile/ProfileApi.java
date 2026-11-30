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

    /** @throws com.fintrack.shared.ApiException 404 NOT_FOUND "Complete onboarding first" */
    ZoneId requireTimeZone(UUID userId);

    /** Today's business date in the user's time zone. Requires onboarding. */
    java.time.LocalDate today(UUID userId);

    Optional<DayOfWeek> weekStartOf(UUID userId);

    /** NORMAL when the user hasn't onboarded. */
    AnomalySensitivity anomalySensitivityOf(UUID userId);

    /** IDs of all users that completed onboarding (used by the hourly job tick). */
    List<UUID> onboardedUserIds();
}
