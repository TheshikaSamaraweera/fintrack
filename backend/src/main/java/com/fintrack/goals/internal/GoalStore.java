package com.fintrack.goals.internal;

import com.fintrack.goals.GoalStatus;
import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
class GoalStore {

    record Goal(UUID id, UUID userId, String name, String icon, Money targetAmount, LocalDate targetDate, int priority,
                GoalStatus status, Instant achievedAt, Instant createdAt) {

        Goal withValues(String name, String icon, Money target, LocalDate targetDate) {
            return new Goal(id, userId, name, icon, target, targetDate, priority, status, achievedAt, createdAt);
        }

        Goal withStatus(GoalStatus status, Instant achievedAt) {
            return new Goal(id, userId, name, icon, targetAmount, targetDate, priority, status, achievedAt, createdAt);
        }
    }

    record MilestoneRow(int percent, Instant reachedAt) {
    }

    private static final String COLUMNS =
            "id, user_id, name, icon, target_amount, target_date, priority, status, achieved_at, created_at";

    private static final RowMapper<Goal> MAPPER = (rs, i) -> new Goal(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getString("name"), rs.getString("icon"),
            Money.of(rs.getBigDecimal("target_amount")),
            rs.getDate("target_date") == null ? null : rs.getDate("target_date").toLocalDate(),
            rs.getInt("priority"), GoalStatus.valueOf(rs.getString("status")),
            rs.getTimestamp("achieved_at") == null ? null : rs.getTimestamp("achieved_at").toInstant(),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbc;

    GoalStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Goal> find(UUID userId, UUID id) {
        return jdbc.query("select " + COLUMNS + " from goal where id = ? and user_id = ?", MAPPER, id, userId)
                .stream().findFirst();
    }

    /** Ordered by priority (1 = highest), then name. */
    List<Goal> list(UUID userId, boolean includeArchived) {
        return jdbc.query("select " + COLUMNS + " from goal where user_id = ?"
                + (includeArchived ? "" : " and status <> 'ARCHIVED'")
                + " order by status = 'ARCHIVED', priority, lower(name)", MAPPER, userId);
    }

    Optional<Goal> topPriorityActive(UUID userId) {
        return jdbc.query("select " + COLUMNS + " from goal where user_id = ? and status = 'ACTIVE'"
                + " order by priority, lower(name) limit 1", MAPPER, userId).stream().findFirst();
    }

    boolean nameTaken(UUID userId, String name, UUID exceptId) {
        Boolean taken = jdbc.queryForObject("""
                select exists (select 1 from goal where user_id = ? and lower(name) = lower(?)
                               and status <> 'ARCHIVED' and (?::uuid is null or id <> ?::uuid))
                """, Boolean.class, userId, name, exceptId, exceptId);
        return Boolean.TRUE.equals(taken);
    }

    int nextPriority(UUID userId) {
        Integer max = jdbc.queryForObject("select max(priority) from goal where user_id = ? and status <> 'ARCHIVED'",
                Integer.class, userId);
        return max == null ? 1 : max + 1;
    }

    void insert(Goal g) {
        jdbc.update("insert into goal (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", g.id(), g.userId(),
                g.name(), g.icon(), g.targetAmount().amount(), g.targetDate() == null ? null : Date.valueOf(g.targetDate()),
                g.priority(), g.status().name(), g.achievedAt() == null ? null : Timestamp.from(g.achievedAt()),
                Timestamp.from(g.createdAt()));
    }

    void update(Goal g) {
        jdbc.update("""
                        update goal set name = ?, icon = ?, target_amount = ?, target_date = ?, priority = ?, status = ?,
                                        achieved_at = ?
                        where id = ? and user_id = ?
                        """, g.name(), g.icon(), g.targetAmount().amount(),
                g.targetDate() == null ? null : Date.valueOf(g.targetDate()), g.priority(), g.status().name(),
                g.achievedAt() == null ? null : Timestamp.from(g.achievedAt()), g.id(), g.userId());
    }

    void setPriority(UUID userId, UUID id, int priority) {
        jdbc.update("update goal set priority = ? where id = ? and user_id = ?", priority, id, userId);
    }

    void delete(UUID userId, UUID id) {
        jdbc.update("delete from goal where id = ? and user_id = ?", id, userId);
    }

    List<MilestoneRow> milestones(UUID goalId) {
        return jdbc.query("select percent, reached_at from goal_milestone where goal_id = ? order by percent",
                (rs, i) -> new MilestoneRow(rs.getInt(1), rs.getTimestamp(2).toInstant()), goalId);
    }

    Set<Integer> reachedPercents(UUID goalId) {
        return new HashSet<>(jdbc.queryForList("select percent from goal_milestone where goal_id = ?", Integer.class,
                goalId));
    }

    /** @return true if this call recorded the milestone (it wasn't reached before) */
    boolean recordMilestone(UUID goalId, int percent, Instant at) {
        return jdbc.update("""
                insert into goal_milestone (goal_id, percent, reached_at) values (?, ?, ?)
                on conflict (goal_id, percent) do nothing
                """, goalId, percent, Timestamp.from(at)) == 1;
    }
}
