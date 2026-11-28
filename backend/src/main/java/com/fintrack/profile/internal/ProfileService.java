package com.fintrack.profile.internal;

import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
class ProfileService implements ProfileApi {

    private final ProfileRepository profiles;
    private final Clock clock;

    ProfileService(ProfileRepository profiles, Clock clock) {
        this.profiles = profiles;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    Optional<Profile> find(UUID userId) {
        return profiles.findById(userId);
    }

    /** Onboarding is an upsert, so retrying the wizard step is harmless. */
    @Transactional
    Profile onboard(UUID userId, ProfileValues values) {
        Profile profile = profiles.findById(userId).orElseGet(() -> new Profile(userId, clock.instant()));
        profile.apply(values, clock.instant());
        return profiles.save(profile);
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
    public Optional<DayOfWeek> weekStartOf(UUID userId) {
        return profiles.findById(userId).map(Profile::weekStart);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> onboardedUserIds() {
        return profiles.findAllUserIds();
    }
}
