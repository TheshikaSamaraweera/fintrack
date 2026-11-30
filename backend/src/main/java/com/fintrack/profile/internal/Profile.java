package com.fintrack.profile.internal;

import com.fintrack.profile.AnomalySensitivity;
import com.fintrack.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "profile")
class Profile extends AssignedIdEntity<UUID> {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "time_zone", nullable = false)
    private String timeZone;

    @Enumerated(EnumType.STRING)
    @Column(name = "week_start", nullable = false)
    private DayOfWeek weekStart;

    @Column(nullable = false)
    private String locale;

    @Enumerated(EnumType.STRING)
    @Column(name = "anomaly_sensitivity", nullable = false)
    private AnomalySensitivity anomalySensitivity = AnomalySensitivity.NORMAL;

    @Column(name = "onboarded_at", nullable = false)
    private Instant onboardedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Profile() {
    }

    Profile(UUID userId, Instant now) {
        this.userId = userId;
        this.onboardedAt = now;
        this.updatedAt = now;
    }

    void apply(ProfileValues v, Instant now) {
        this.displayName = v.displayName();
        this.currency = v.currency();
        this.timeZone = v.timeZone();
        this.weekStart = v.weekStart();
        this.locale = v.locale();
        if (v.anomalySensitivity() != null) {
            this.anomalySensitivity = v.anomalySensitivity();
        }
        this.updatedAt = now;
    }

    @Override
    public UUID getId() {
        return userId;
    }

    String displayName() {
        return displayName;
    }

    String currency() {
        return currency;
    }

    String timeZone() {
        return timeZone;
    }

    DayOfWeek weekStart() {
        return weekStart;
    }

    String locale() {
        return locale;
    }

    AnomalySensitivity anomalySensitivity() {
        return anomalySensitivity;
    }
}
