package com.fintrack.budgeting.internal;

import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class IncomeSourceStore {

    enum IncomeType { SALARY, FREELANCE, RENTAL, OTHER }

    enum Recurrence { MONTHLY, ONE_TIME }

    record IncomeSource(UUID id, UUID userId, String name, IncomeType type, Money expectedAmount,
                        Recurrence recurrence, Integer dayOfMonth, boolean active) {
    }

    private static final RowMapper<IncomeSource> MAPPER = (rs, i) -> new IncomeSource(
            rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("name"),
            IncomeType.valueOf(rs.getString("type")),
            rs.getBigDecimal("expected_amount") == null ? null : Money.of(rs.getBigDecimal("expected_amount")),
            Recurrence.valueOf(rs.getString("recurrence")),
            rs.getObject("day_of_month") == null ? null : rs.getInt("day_of_month"), rs.getBoolean("active"));

    private static final String COLUMNS = "id, user_id, name, type, expected_amount, recurrence, day_of_month, active";

    private final JdbcTemplate jdbc;

    IncomeSourceStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<IncomeSource> listActive(UUID userId) {
        return jdbc.query("select " + COLUMNS + " from income_source where user_id = ? and active order by created_at, id",
                MAPPER, userId);
    }

    Optional<IncomeSource> findActive(UUID userId, UUID id) {
        return jdbc.query("select " + COLUMNS + " from income_source where id = ? and user_id = ? and active",
                MAPPER, id, userId).stream().findFirst();
    }

    void insert(IncomeSource s, Instant now) {
        jdbc.update("insert into income_source (" + COLUMNS + ", created_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                s.id(), s.userId(), s.name(), s.type().name(),
                s.expectedAmount() == null ? null : s.expectedAmount().amount(), s.recurrence().name(),
                s.dayOfMonth(), s.active(), Timestamp.from(now));
    }

    void update(IncomeSource s) {
        jdbc.update("""
                        update income_source set name = ?, type = ?, expected_amount = ?, recurrence = ?, day_of_month = ?
                        where id = ? and user_id = ?
                        """, s.name(), s.type().name(), s.expectedAmount() == null ? null : s.expectedAmount().amount(),
                s.recurrence().name(), s.dayOfMonth(), s.id(), s.userId());
    }

    /** Income sources are never hard-deleted: past income journals point at them. */
    int deactivate(UUID userId, UUID id) {
        return jdbc.update("update income_source set active = false where id = ? and user_id = ? and active", id, userId);
    }
}
