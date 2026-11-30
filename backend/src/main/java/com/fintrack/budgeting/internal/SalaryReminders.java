package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.SalaryExpected;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.shared.Money;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

/**
 * "Did you receive your salary?" (SPEC §4.15). On or after a monthly source's day (clamped to the month's
 * length), if nothing from it was recorded this month, publish {@link SalaryExpected} once per source/month.
 * Sources created after this month's due day wait for next month.
 */
@Component
class SalaryReminders {

    static final String SALARY_REMINDER = "SALARY_REMINDER";

    private final JdbcTemplate jdbc;
    private final LedgerService ledger;
    private final JobRunLog jobRunLog;
    private final ApplicationEventPublisher events;

    SalaryReminders(JdbcTemplate jdbc, LedgerService ledger, JobRunLog jobRunLog, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.jobRunLog = jobRunLog;
        this.events = events;
    }

    private record Source(UUID id, String name, Money expected, int dayOfMonth, LocalDate createdOn) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    int run(UUID userId, ZoneId zone, LocalDate today) {
        YearMonth month = YearMonth.from(today);
        int sent = 0;
        for (Source s : jdbc.query("""
                        select id, name, expected_amount, day_of_month, created_at from income_source
                        where user_id = ? and active and recurrence = 'MONTHLY'
                        """, (rs, i) -> new Source(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getBigDecimal(3) == null ? null : Money.of(rs.getBigDecimal(3)), rs.getInt(4),
                        LocalDate.ofInstant(rs.getTimestamp(5).toInstant(), zone)),
                userId)) {
            LocalDate due = month.atDay(Math.min(s.dayOfMonth(), month.lengthOfMonth()));
            if (today.isBefore(due) || s.createdOn().isAfter(due)) {
                continue;
            }
            Money received = ledger.netFlows(userId, LedgerAccountRef.income(s.id()), month.atDay(1),
                    month.atEndOfMonth()).getOrDefault(JournalType.INCOME, Money.ZERO);
            if (!received.isZero()) {
                continue;
            }
            if (jobRunLog.tryClaim(SALARY_REMINDER, userId, s.id() + ":" + month)) {
                events.publishEvent(new SalaryExpected(userId, s.id(), s.name(), s.expected(), due));
                sent++;
            }
        }
        return sent;
    }
}
