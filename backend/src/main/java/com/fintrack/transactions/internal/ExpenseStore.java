package com.fintrack.transactions.internal;

import com.fintrack.shared.Money;
import com.fintrack.transactions.CategoryTotal;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

@Repository
class ExpenseStore {

    record Expense(UUID journalId, UUID userId, UUID accountId, UUID categoryId, Money amount, LocalDate businessDate,
                   Instant occurredAt, String note, boolean excludedFromLimit, UUID replaces, boolean reversed) {
    }

    /** Keyset position for "newest first" paging. */
    record Cursor(Instant occurredAt, UUID journalId) {
    }

    private static final String COLUMNS = "journal_id, user_id, account_id, category_id, amount, business_date, "
            + "occurred_at, note, excluded_from_limit, replaces, reversed_at";

    private static final RowMapper<Expense> MAPPER = (rs, i) -> new Expense(rs.getObject("journal_id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getObject("account_id", UUID.class),
            rs.getObject("category_id", UUID.class), Money.of(rs.getBigDecimal("amount")),
            rs.getDate("business_date").toLocalDate(), rs.getTimestamp("occurred_at").toInstant(), rs.getString("note"),
            rs.getBoolean("excluded_from_limit"), rs.getObject("replaces", UUID.class),
            rs.getTimestamp("reversed_at") != null);

    private final JdbcTemplate jdbc;

    ExpenseStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(Expense e) {
        jdbc.update("insert into expense_detail (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, null)",
                e.journalId(), e.userId(), e.accountId(), e.categoryId(), e.amount().amount(),
                Date.valueOf(e.businessDate()), Timestamp.from(e.occurredAt()), e.note(), e.excludedFromLimit(),
                e.replaces());
    }

    void markReversed(UUID userId, UUID journalId, Instant at) {
        jdbc.update("update expense_detail set reversed_at = ? where journal_id = ? and user_id = ? and reversed_at is null",
                Timestamp.from(at), journalId, userId);
    }

    Optional<Expense> find(UUID userId, UUID journalId) {
        return jdbc.query("select " + COLUMNS + " from expense_detail where journal_id = ? and user_id = ?",
                MAPPER, journalId, userId).stream().findFirst();
    }

    List<Expense> page(UUID userId, UUID accountId, LocalDate from, LocalDate to, UUID categoryId, Cursor after,
                       int limit) {
        StringBuilder sql = new StringBuilder("select " + COLUMNS
                + " from expense_detail where user_id = ? and account_id = ? and reversed_at is null");
        List<Object> args = new ArrayList<>(List.of(userId, accountId));
        if (from != null) {
            sql.append(" and business_date >= ?");
            args.add(Date.valueOf(from));
        }
        if (to != null) {
            sql.append(" and business_date <= ?");
            args.add(Date.valueOf(to));
        }
        if (categoryId != null) {
            sql.append(" and category_id = ?");
            args.add(categoryId);
        }
        if (after != null) {
            sql.append(" and (occurred_at, journal_id) < (?, ?)");
            args.add(Timestamp.from(after.occurredAt()));
            args.add(after.journalId());
        }
        sql.append(" order by occurred_at desc, journal_id desc limit ?");
        args.add(limit);
        return jdbc.query(sql.toString(), MAPPER, args.toArray());
    }

    /** Every live expense of the user in the range, oldest first (CSV export). */
    List<Expense> all(UUID userId, LocalDate from, LocalDate to) {
        return jdbc.query("select " + COLUMNS + " from expense_detail where user_id = ? and reversed_at is null"
                        + " and business_date between ? and ? order by occurred_at, journal_id",
                MAPPER, userId, java.sql.Date.valueOf(from), java.sql.Date.valueOf(to));
    }

    Map<LocalDate, Money> limitSpendByDay(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        Map<LocalDate, Money> result = new TreeMap<>();
        jdbc.query("""
                select business_date, sum(amount) from expense_detail
                where user_id = ? and account_id = ? and reversed_at is null and not excluded_from_limit
                  and business_date between ? and ?
                group by business_date
                """, rs -> {
            result.put(rs.getDate(1).toLocalDate(), Money.of(rs.getBigDecimal(2)));
        }, userId, accountId, Date.valueOf(from), Date.valueOf(to));
        return result;
    }

    Money totalSpent(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return Money.of(jdbc.queryForObject("""
                select coalesce(sum(amount), 0) from expense_detail
                where user_id = ? and account_id = ? and reversed_at is null and business_date between ? and ?
                """, java.math.BigDecimal.class, userId, accountId, Date.valueOf(from), Date.valueOf(to)));
    }

    List<CategoryTotal> byCategory(UUID userId, UUID accountId, LocalDate from, LocalDate to) {
        return jdbc.query("""
                        select c.id, c.name, c.icon, sum(e.amount) as total, count(*) as n
                        from expense_detail e join category c on c.id = e.category_id
                        where e.user_id = ? and e.reversed_at is null and e.business_date between ? and ?
                          and (?::uuid is null or e.account_id = ?::uuid)
                        group by c.id, c.name, c.icon
                        order by total desc, c.name
                        """, (rs, i) -> new CategoryTotal(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        Money.of(rs.getBigDecimal(4)), rs.getInt(5)),
                userId, Date.valueOf(from), Date.valueOf(to), accountId, accountId);
    }

    Map<LocalDate, Map<UUID, Money>> limitSpendByDayAndCategory(UUID userId, UUID accountId, LocalDate from,
                                                                LocalDate to) {
        Map<LocalDate, Map<UUID, Money>> result = new TreeMap<>();
        jdbc.query("""
                select business_date, category_id, sum(amount) from expense_detail
                where user_id = ? and account_id = ? and reversed_at is null and not excluded_from_limit
                  and business_date between ? and ?
                group by business_date, category_id
                """, rs -> {
            result.computeIfAbsent(rs.getDate(1).toLocalDate(), d -> new java.util.HashMap<>())
                    .put(rs.getObject(2, UUID.class), Money.of(rs.getBigDecimal(3)));
        }, userId, accountId, Date.valueOf(from), Date.valueOf(to));
        return result;
    }

    int daysWithLimitSpend(UUID userId, UUID accountId, LocalDate through) {
        Integer n = jdbc.queryForObject("""
                select count(distinct business_date) from expense_detail
                where user_id = ? and account_id = ? and reversed_at is null and not excluded_from_limit
                  and business_date <= ?
                """, Integer.class, userId, accountId, Date.valueOf(through));
        return n == null ? 0 : n;
    }

    Optional<LocalDate> firstLimitSpendDate(UUID userId, UUID accountId) {
        Date first = jdbc.queryForObject("""
                select min(business_date) from expense_detail
                where user_id = ? and account_id = ? and reversed_at is null and not excluded_from_limit
                """, Date.class, userId, accountId);
        return Optional.ofNullable(first).map(Date::toLocalDate);
    }

    Map<UUID, com.fintrack.transactions.CategoryRef> categories(UUID userId) {
        Map<UUID, com.fintrack.transactions.CategoryRef> result = new java.util.HashMap<>();
        jdbc.query("select id, name, icon from category where user_id = ?", rs -> {
            UUID id = rs.getObject(1, UUID.class);
            result.put(id, new com.fintrack.transactions.CategoryRef(id, rs.getString(2), rs.getString(3)));
        }, userId);
        return result;
    }

    Money totalSpentAll(UUID userId, LocalDate from, LocalDate to) {
        return Money.of(jdbc.queryForObject("""
                select coalesce(sum(amount), 0) from expense_detail
                where user_id = ? and reversed_at is null and business_date between ? and ?
                """, java.math.BigDecimal.class, userId, Date.valueOf(from), Date.valueOf(to)));
    }
}
