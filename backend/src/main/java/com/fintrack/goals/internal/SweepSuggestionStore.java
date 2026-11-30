package com.fintrack.goals.internal;

import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class SweepSuggestionStore {

    enum Status { PENDING, ACCEPTED, DISMISSED }

    record Suggestion(UUID id, UUID userId, UUID accountId, UUID goalId, Money amount, LocalDate businessDate,
                      LocalDate expiresOn, Status status, UUID journalId) {

        boolean expired(LocalDate today) {
            return status == Status.PENDING && today.isAfter(expiresOn);
        }
    }

    private static final String COLUMNS =
            "id, user_id, account_id, goal_id, amount, business_date, expires_on, status, journal_id";

    private static final RowMapper<Suggestion> MAPPER = (rs, i) -> new Suggestion(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getObject("account_id", UUID.class),
            rs.getObject("goal_id", UUID.class), Money.of(rs.getBigDecimal("amount")),
            rs.getDate("business_date").toLocalDate(), rs.getDate("expires_on").toLocalDate(),
            Status.valueOf(rs.getString("status")), rs.getObject("journal_id", UUID.class));

    private final JdbcTemplate jdbc;

    SweepSuggestionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Ignored if this account/day already has a suggestion. */
    void insertIfAbsent(Suggestion s, Instant now) {
        jdbc.update("insert into sweep_suggestion (" + COLUMNS + ", created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                        + " on conflict (account_id, business_date) do nothing",
                s.id(), s.userId(), s.accountId(), s.goalId(), s.amount().amount(), Date.valueOf(s.businessDate()),
                Date.valueOf(s.expiresOn()), s.status().name(), s.journalId(), Timestamp.from(now));
    }

    Optional<Suggestion> find(UUID userId, UUID id) {
        return jdbc.query("select " + COLUMNS + " from sweep_suggestion where id = ? and user_id = ?", MAPPER, id,
                userId).stream().findFirst();
    }

    /** Pending and not yet expired, newest day first. */
    List<Suggestion> pending(UUID userId, LocalDate today) {
        return jdbc.query("select " + COLUMNS + " from sweep_suggestion where user_id = ? and status = 'PENDING'"
                + " and expires_on >= ? order by business_date desc, id", MAPPER, userId, Date.valueOf(today));
    }

    void resolve(UUID id, Status status, UUID goalId, UUID journalId, Instant now) {
        jdbc.update("update sweep_suggestion set status = ?, goal_id = ?, journal_id = ?, resolved_at = ? where id = ?",
                status.name(), goalId, journalId, Timestamp.from(now), id);
    }
}
