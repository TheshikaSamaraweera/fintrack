package com.fintrack.transactions.internal;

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
import java.util.Set;
import java.util.UUID;

@Repository
class RecurringStore {

    record Recurring(UUID id, UUID userId, UUID accountId, UUID categoryId, String name, Money amount, int dayOfMonth,
                     boolean active, LocalDate createdOn, Instant createdAt) {
    }

    enum DueStatus { PENDING, CONFIRMED, SKIPPED, MISSED }

    record Due(UUID id, UUID userId, UUID recurringId, LocalDate dueDate, Money amount, DueStatus status,
               UUID journalId, String name, UUID accountId, UUID categoryId) {
    }

    private static final RowMapper<Recurring> RECURRING = (rs, i) -> new Recurring(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getObject("account_id", UUID.class),
            rs.getObject("category_id", UUID.class), rs.getString("name"), Money.of(rs.getBigDecimal("amount")),
            rs.getInt("day_of_month"), rs.getBoolean("active"), rs.getDate("created_on").toLocalDate(),
            rs.getTimestamp("created_at").toInstant());

    private static final String DUE_SELECT = """
            select d.id, d.user_id, d.recurring_id, d.due_date, d.amount, d.status, d.journal_id,
                   r.name, r.account_id, r.category_id
            from recurring_due d join recurring_expense r on r.id = d.recurring_id
            """;

    private static final RowMapper<Due> DUE = (rs, i) -> new Due(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getObject("recurring_id", UUID.class),
            rs.getDate("due_date").toLocalDate(), Money.of(rs.getBigDecimal("amount")),
            DueStatus.valueOf(rs.getString("status")), rs.getObject("journal_id", UUID.class), rs.getString("name"),
            rs.getObject("account_id", UUID.class), rs.getObject("category_id", UUID.class));

    private final JdbcTemplate jdbc;

    RecurringStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Recurring> list(UUID userId) {
        return jdbc.query("select * from recurring_expense where user_id = ? order by day_of_month, lower(name), id",
                RECURRING, userId);
    }

    List<Recurring> listForAccount(UUID userId, UUID accountId) {
        return jdbc.query("select * from recurring_expense where user_id = ? and account_id = ?", RECURRING, userId,
                accountId);
    }

    Optional<Recurring> find(UUID userId, UUID id) {
        return jdbc.query("select * from recurring_expense where id = ? and user_id = ?", RECURRING, id, userId)
                .stream().findFirst();
    }

    int count(UUID userId) {
        Integer n = jdbc.queryForObject("select count(*) from recurring_expense where user_id = ?", Integer.class,
                userId);
        return n == null ? 0 : n;
    }

    void insert(Recurring r) {
        jdbc.update("""
                        insert into recurring_expense (id, user_id, account_id, category_id, name, amount, day_of_month,
                                                       active, created_on, created_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """, r.id(), r.userId(), r.accountId(), r.categoryId(), r.name(), r.amount().amount(),
                r.dayOfMonth(), r.active(), Date.valueOf(r.createdOn()), Timestamp.from(r.createdAt()));
    }

    void update(Recurring r) {
        jdbc.update("""
                        update recurring_expense set account_id = ?, category_id = ?, name = ?, amount = ?,
                                                     day_of_month = ?, active = ?
                        where id = ? and user_id = ?
                        """, r.accountId(), r.categoryId(), r.name(), r.amount().amount(), r.dayOfMonth(), r.active(),
                r.id(), r.userId());
    }

    boolean delete(UUID userId, UUID id) {
        return jdbc.update("delete from recurring_expense where id = ? and user_id = ?", id, userId) == 1;
    }

    /** @return the new due's id, or empty if one already exists for that bill and date */
    Optional<UUID> insertDueIfAbsent(Recurring r, LocalDate dueDate, Instant now) {
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
                        insert into recurring_due (id, user_id, recurring_id, due_date, amount, status, created_at)
                        values (?, ?, ?, ?, ?, 'PENDING', ?)
                        on conflict (recurring_id, due_date) do nothing
                        """, id, r.userId(), r.id(), Date.valueOf(dueDate), r.amount().amount(), Timestamp.from(now));
        return inserted == 1 ? Optional.of(id) : Optional.empty();
    }

    List<Due> dues(UUID userId, DueStatus status) {
        return jdbc.query(DUE_SELECT + " where d.user_id = ? and (?::text is null or d.status = ?) "
                + "order by d.due_date desc, r.name, d.id limit 200", DUE, userId, status == null ? null : status.name(),
                status == null ? null : status.name());
    }

    Optional<Due> findDue(UUID userId, UUID id) {
        return jdbc.query(DUE_SELECT + " where d.id = ? and d.user_id = ?", DUE, id, userId).stream().findFirst();
    }

    void settle(UUID dueId, DueStatus status, UUID journalId, Instant now) {
        jdbc.update("update recurring_due set status = ?, journal_id = ?, settled_at = ? where id = ?", status.name(),
                journalId, Timestamp.from(now), dueId);
    }

    /** Bills of this account whose due in [from, to] is no longer pending. */
    Set<UUID> settledBetween(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return Set.copyOf(jdbc.queryForList("""
                select d.recurring_id from recurring_due d join recurring_expense r on r.id = d.recurring_id
                where d.user_id = ? and r.account_id = ? and d.status <> 'PENDING' and d.due_date between ? and ?
                """, UUID.class, userId, accountId, Date.valueOf(from), Date.valueOf(to)));
    }

    /** Month close: what was never confirmed or skipped is missed (a closed month takes no new expenses). */
    int markMissedThrough(UUID userId, LocalDate through, Instant now) {
        return jdbc.update("""
                update recurring_due set status = 'MISSED', settled_at = ?
                where user_id = ? and status = 'PENDING' and due_date <= ?
                """, Timestamp.from(now), userId, Date.valueOf(through));
    }
}
