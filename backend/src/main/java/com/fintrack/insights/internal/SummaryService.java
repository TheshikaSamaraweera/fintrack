package com.fintrack.insights.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.budgeting.MonthClosed;
import com.fintrack.insights.SummaryReady;
import com.fintrack.insights.SummaryScope;
import com.fintrack.profile.ProfileApi;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Week and month summaries: snapshots written at close, served from the snapshot once closed, computed live
 * before that. A later edit to an expense inside a closed week/month rebuilds the affected snapshots, so they
 * stay equal to a fresh computation (they're derived data).
 */
@Service
@RegisterReflectionForBinding({Summaries.WeeklySummary.class, Summaries.MonthlySummary.class})
class SummaryService {

    private final SummaryBuilder builder;
    private final SummaryStore store;
    private final AccountsApi accounts;
    private final ProfileApi profiles;
    private final ObjectMapper json;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    SummaryService(SummaryBuilder builder, SummaryStore store, AccountsApi accounts, ProfileApi profiles,
                   ObjectMapper json, ApplicationEventPublisher events, Clock clock) {
        this.builder = builder;
        this.store = store;
        this.accounts = accounts;
        this.profiles = profiles;
        this.json = json;
        this.events = events;
        this.clock = clock;
    }

    // ---- reads -----------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    Summaries.WeeklySummary weekly(UUID userId, UUID accountId, LocalDate weekStart) {
        return store.find(userId, SummaryScope.WEEK, accountId, weekStart)
                .map(payload -> read(payload, Summaries.WeeklySummary.class))
                .orElseGet(() -> builder.weekly(userId, accountId, weekStart, profiles.today(userId)));
    }

    @Transactional(readOnly = true)
    Summaries.MonthlySummary monthly(UUID userId, YearMonth month) {
        return store.find(userId, SummaryScope.MONTH, null, month.atDay(1))
                .map(payload -> read(payload, Summaries.MonthlySummary.class))
                .orElseGet(() -> builder.monthly(userId, month, profiles.today(userId)));
    }

    // ---- snapshots -------------------------------------------------------------------------------------------

    /** Week close: one snapshot for all accounts and one per open account. */
    void closeWeek(UUID userId, LocalDate weekStart) {
        writeWeek(userId, null, weekStart);
        for (AccountInfo account : accounts.list(userId, false)) {
            writeWeek(userId, account.id(), weekStart);
        }
        events.publishEvent(new SummaryReady(userId, SummaryScope.WEEK, weekStart, weekStart.plusDays(6)));
    }

    @EventListener
    void onMonthClosed(MonthClosed e) {
        writeMonth(e.userId(), e.yearMonth());
        events.publishEvent(new SummaryReady(e.userId(), SummaryScope.MONTH, e.yearMonth().atDay(1),
                e.yearMonth().atEndOfMonth()));
    }

    /** Called by {@link DayCloser} after it recomputed the day result for a past edit. */
    void rebuildCovering(UUID userId, LocalDate date) {
        for (SummaryStore.Key key : store.covering(userId, date)) {
            if (key.scope() == SummaryScope.WEEK) {
                if (key.accountId() == null || accounts.find(userId, key.accountId()).isPresent()) {
                    writeWeek(userId, key.accountId(), key.start());
                }
            } else {
                writeMonth(userId, YearMonth.from(key.start()));
            }
        }
    }

    private void writeWeek(UUID userId, UUID accountId, LocalDate weekStart) {
        Summaries.WeeklySummary summary = builder.weekly(userId, accountId, weekStart, profiles.today(userId));
        store.upsert(userId, SummaryScope.WEEK, accountId, weekStart, weekStart.plusDays(6), write(summary),
                clock.instant());
    }

    private void writeMonth(UUID userId, YearMonth month) {
        Summaries.MonthlySummary summary = builder.monthly(userId, month, profiles.today(userId));
        store.upsert(userId, SummaryScope.MONTH, null, month.atDay(1), month.atEndOfMonth(), write(summary),
                clock.instant());
    }

    private String write(Object summary) {
        try {
            return json.writeValueAsString(summary);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Couldn't serialize summary", e);
        }
    }

    private <T> T read(String payload, Class<T> type) {
        try {
            return json.readValue(payload, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Couldn't read summary snapshot", e);
        }
    }
}
