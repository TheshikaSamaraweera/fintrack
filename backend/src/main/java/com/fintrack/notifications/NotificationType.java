package com.fintrack.notifications;

/** Phase 2 in-app notification types (SPEC §4.15). Evening reminders and FD maturity arrive in Phase 3. */
public enum NotificationType {
    LIMIT_NEAR, LIMIT_EXCEEDED, WEEKLY_SUMMARY, MONTHLY_SUMMARY, ANOMALY, GOAL_MILESTONE, SALARY_EXPECTED
}
