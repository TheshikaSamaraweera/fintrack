package com.fintrack.notifications.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.FixedDeposit;
import com.fintrack.budgeting.DailyStep;
import com.fintrack.notifications.NotificationType;
import com.fintrack.transactions.ExpenseQueries;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Time-based notifications, run by budgeting's JobRunner each hourly tick and lazy catch-up (SPEC §4.15).
 * Each fires at most once (dedupe key), within the hour after it's due.
 * <ul>
 *   <li>Evening log reminder: at or after the user's chosen local hour, unless an expense was logged today.</li>
 *   <li>FD maturity: from 7 days before the maturity date until it matures.</li>
 * </ul>
 */
@Component
class NotificationReminders implements DailyStep {

    private final NotificationListeners notifications;
    private final NotificationSettingsStore settings;
    private final ExpenseQueries expenses;
    private final AccountsApi accounts;

    NotificationReminders(NotificationListeners notifications, NotificationSettingsStore settings,
                          ExpenseQueries expenses, AccountsApi accounts) {
        this.notifications = notifications;
        this.settings = settings;
        this.expenses = expenses;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public int run(UUID userId, ZonedDateTime now) {
        return eveningReminder(userId, now) + maturityReminders(userId, now.toLocalDate());
    }

    private int eveningReminder(UUID userId, ZonedDateTime now) {
        Integer hour = settings.get(userId).eveningHour();
        LocalDate today = now.toLocalDate();
        if (hour == null || now.getHour() < hour || accounts.list(userId, false).isEmpty()
                || !expenses.totalSpentAll(userId, today, today).isZero()) {
            return 0;
        }
        return notifications.add(userId, NotificationType.EVENING_REMINDER, "Anything to log today?",
                "Add today's spending while you remember it.", "/?add=1", "evening:" + today) ? 1 : 0;
    }

    private int maturityReminders(UUID userId, LocalDate today) {
        int sent = 0;
        for (Map.Entry<UUID, FixedDeposit> e : accounts.fixedDeposits(userId).entrySet()) {
            FixedDeposit fd = e.getValue();
            if (today.isBefore(fd.reminderDate()) || today.isAfter(fd.maturityDate())) {
                continue;
            }
            String name = accounts.find(userId, e.getKey()).map(AccountInfo::name).orElse("Your fixed deposit");
            String next = fd.autoRenew() ? "It's set to renew automatically."
                    : "Decide whether to renew it or move the money.";
            if (notifications.add(userId, NotificationType.FD_MATURITY, name + " matures on " + fd.maturityDate(),
                    "Expected at maturity: " + fd.maturityValue() + ". " + next, "/accounts/" + e.getKey(),
                    "fd:" + e.getKey() + ":" + fd.maturityDate())) {
                sent++;
            }
        }
        return sent;
    }
}
