package com.fintrack.notifications;

/** Notification types (SPEC §4.15). Every type appears in-app; push is per type (notification settings). */
public enum NotificationType {
    LIMIT_NEAR, LIMIT_EXCEEDED, WEEKLY_SUMMARY, MONTHLY_SUMMARY, ANOMALY, GOAL_MILESTONE, SALARY_EXPECTED,
    EVENING_REMINDER, BILL_DUE, FD_MATURITY
}
