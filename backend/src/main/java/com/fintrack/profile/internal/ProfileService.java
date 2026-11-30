package com.fintrack.profile.internal;

import com.fintrack.profile.AnomalySensitivity;
import com.fintrack.profile.ProfileApi;
import com.fintrack.profile.UserOnboarded;
import com.fintrack.shared.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class ProfileService implements ProfileApi {

    private final ProfileRepository profiles;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    ProfileService(ProfileRepository profiles, Clock clock, ApplicationEventPublisher events) {
        this.profiles = profiles;
        this.clock = clock;
        this.events = events;
    }

    @Transactional(readOnly = true)
    Optional<Profile> find(UUID userId) {
        return profiles.findById(userId);
    }

    /** Onboarding is an upsert, so retrying the wizard step is harmless. */
    @Transactional
    Profile onboard(UUID userId, ProfileValues values) {
        Optional<Profile> existing = profiles.findById(userId);
        Profile profile = existing.orElseGet(() -> new Profile(userId, clock.instant()));
        profile.apply(values, clock.instant());
        Profile saved = profiles.save(profile);
        // Listeners run in this transaction and must be idempotent (onboarding may be retried).
        events.publishEvent(new UserOnboarded(userId, existing.isEmpty()));
        return saved;
    }

    @Transactional
    Profile update(UUID userId, ProfileValues values) {
        Profile profile = profiles.findById(userId)
                .orElseThrow(() -> ApiException.notFound("Complete onboarding first"));
        profile.apply(values, clock.instant());
        return profile;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ZoneId> timeZoneOf(UUID userId) {
        return profiles.findById(userId).map(p -> ZoneId.of(p.timeZone()));
    }

    @Override
    @Transactional(readOnly = true)
    public ZoneId requireTimeZone(UUID userId) {
        return timeZoneOf(userId).orElseThrow(() -> ApiException.notFound("Complete onboarding first"));
    }

    @Override
    @Transactional(readOnly = true)
    public LocalDate today(UUID userId) {
        return LocalDate.ofInstant(clock.instant(), requireTimeZone(userId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DayOfWeek> weekStartOf(UUID userId) {
        return profiles.findById(userId).map(Profile::weekStart);
    }

    @Override
    @Transactional(readOnly = true)
    public AnomalySensitivity anomalySensitivityOf(UUID userId) {
        return profiles.findById(userId).map(Profile::anomalySensitivity).orElse(AnomalySensitivity.NORMAL);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> onboardedUserIds() {
        return profiles.findAllUserIds();
    }
}
