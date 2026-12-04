package com.fintrack.insights.internal;

import com.fintrack.budgeting.DailyStep;
import com.fintrack.insights.AnomalyDetected;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZonedDateTime;
import java.util.UUID;

/**
 * Notifies ML alerts (SPEC §11 Phase 4). The nightly batch writes them straight to the database and can't
 * send anything, so the next hourly tick or app open does: once per alert ({@code notified_at}), and only for
 * alerts the rules didn't already raise (those were notified at day close). Alerts more than a week old are
 * marked without a notification, so a long-missed run doesn't flood the user.
 */
@Component
class MlAlertNotifier implements DailyStep {

    static final int MAX_AGE_DAYS = 7;

    private final AnomalyStore alerts;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    MlAlertNotifier(AnomalyStore alerts, ApplicationEventPublisher events, Clock clock) {
        this.alerts = alerts;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int run(UUID userId, ZonedDateTime now) {
        int sent = 0;
        for (AnomalyStore.Alert a : alerts.unnotifiedMl(userId)) {
            boolean fresh = !a.businessDate().isBefore(now.toLocalDate().minusDays(MAX_AGE_DAYS));
            if (fresh && !alerts.hasRuleTwin(a)) {
                events.publishEvent(new AnomalyDetected(userId, a.id(), a.accountId(), a.message()));
                sent++;
            }
            alerts.markNotified(userId, a.id(), clock.instant());
        }
        return sent;
    }
}
