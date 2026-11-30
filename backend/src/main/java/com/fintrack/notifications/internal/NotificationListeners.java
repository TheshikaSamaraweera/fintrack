package com.fintrack.notifications.internal;

import com.fintrack.budgeting.SalaryExpected;
import com.fintrack.goals.GoalMilestoneReached;
import com.fintrack.insights.AnomalyDetected;
import com.fintrack.insights.DailyLimitAlert;
import com.fintrack.insights.SummaryReady;
import com.fintrack.insights.SummaryScope;
import com.fintrack.notifications.NotificationType;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Turns domain events into in-app notifications (SPEC §4.15). Listeners run synchronously in the
 * publishing transaction; a dedupe key per event makes every notification appear at most once.
 */
@Component
class NotificationListeners {

    private final NotificationStore store;
    private final Clock clock;

    NotificationListeners(NotificationStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @EventListener
    void on(DailyLimitAlert e) {
        boolean over = e.kind() == DailyLimitAlert.Kind.EXCEEDED;
        String title = over ? "Daily limit exceeded" : "80% of today's limit used";
        String body = over
                ? e.accountName() + ": spent " + e.spent() + " of " + e.limit() + " today."
                : e.accountName() + ": " + e.spent() + " of " + e.limit() + " spent today.";
        add(e.userId(), over ? NotificationType.LIMIT_EXCEEDED : NotificationType.LIMIT_NEAR, title, body,
                "/accounts/" + e.accountId(), (over ? "limit-exceeded:" : "limit-near:") + e.accountId() + ":" + e.date());
    }

    @EventListener
    void on(SummaryReady e) {
        if (e.scope() == SummaryScope.WEEK) {
            add(e.userId(), NotificationType.WEEKLY_SUMMARY, "Your weekly summary is ready",
                    "See how " + e.start() + " – " + e.end() + " went.", "/insights/weekly?weekStart=" + e.start(),
                    "weekly-summary:" + e.start());
        } else {
            YearMonth month = YearMonth.from(e.start());
            add(e.userId(), NotificationType.MONTHLY_SUMMARY, "Your monthly summary is ready",
                    "Your " + month + " summary is ready.", "/insights/monthly?month=" + month,
                    "monthly-summary:" + month);
        }
    }

    @EventListener
    void on(AnomalyDetected e) {
        add(e.userId(), NotificationType.ANOMALY, "Unusual spending", e.message(), "/insights",
                "anomaly:" + e.alertId());
    }

    @EventListener
    void on(GoalMilestoneReached e) {
        String body = e.percent() == 100 ? "You reached your goal “" + e.goalName() + "”!"
                : "You're " + e.percent() + "% of the way to “" + e.goalName() + "”.";
        add(e.userId(), NotificationType.GOAL_MILESTONE, e.percent() == 100 ? "Goal achieved" : "Goal milestone",
                body, "/goals/" + e.goalId(), "goal-milestone:" + e.goalId() + ":" + e.percent());
    }

    @EventListener
    void on(SalaryExpected e) {
        String amount = e.expectedAmount() == null ? "" : " (" + e.expectedAmount() + ")";
        add(e.userId(), NotificationType.SALARY_EXPECTED, "Did you receive your " + e.sourceName() + "?",
                e.sourceName() + amount + " was expected on " + e.dueDate() + ". Record it when it arrives.", "/",
                "salary:" + e.incomeSourceId() + ":" + YearMonth.from(e.dueDate()));
    }

    private void add(UUID userId, NotificationType type, String title, String body, String link, String dedupeKey) {
        store.insertIfAbsent(new NotificationStore.Notification(UUID.randomUUID(), userId, type, title,
                body.length() > 400 ? body.substring(0, 400) : body, link, null, clock.instant()), dedupeKey);
    }
}
