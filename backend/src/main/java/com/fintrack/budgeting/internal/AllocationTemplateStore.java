package com.fintrack.budgeting.internal;

import com.fintrack.shared.Money;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class AllocationTemplateStore {

    record Line(String toType, UUID toId, Money amount) {
    }

    record Template(UUID id, String name, List<Line> lines, Instant createdAt) {

        Money total() {
            return lines.stream().map(Line::amount).reduce(Money.ZERO, Money::plus);
        }
    }

    private final JdbcTemplate jdbc;

    AllocationTemplateStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Template> list(UUID userId) {
        Map<UUID, Template> byId = new LinkedHashMap<>();
        jdbc.query("select id, name, created_at from allocation_template where user_id = ? order by created_at, id",
                rs -> {
                    UUID id = rs.getObject(1, UUID.class);
                    byId.put(id, new Template(id, rs.getString(2), new ArrayList<>(), rs.getTimestamp(3).toInstant()));
                }, userId);
        if (byId.isEmpty()) {
            return List.of();
        }
        jdbc.query("""
                select l.template_id, l.to_type, l.to_id, l.amount from allocation_template_line l
                join allocation_template t on t.id = l.template_id
                where t.user_id = ? order by l.template_id, l.position
                """, rs -> {
            byId.get(rs.getObject(1, UUID.class)).lines().add(new Line(rs.getString(2), rs.getObject(3, UUID.class),
                    Money.of(rs.getBigDecimal(4))));
        }, userId);
        return List.copyOf(byId.values());
    }

    Optional<Template> find(UUID userId, UUID id) {
        return list(userId).stream().filter(t -> t.id().equals(id)).findFirst();
    }

    boolean nameTaken(UUID userId, String name, UUID exceptId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from allocation_template where user_id = ? and lower(name) = lower(?) and id <> ?)
                """, Boolean.class, userId, name, exceptId == null ? new UUID(0, 0) : exceptId));
    }

    int count(UUID userId) {
        Integer n = jdbc.queryForObject("select count(*) from allocation_template where user_id = ?", Integer.class,
                userId);
        return n == null ? 0 : n;
    }

    void save(UUID userId, Template t) {
        int updated = jdbc.update("update allocation_template set name = ? where id = ? and user_id = ?", t.name(),
                t.id(), userId);
        if (updated == 0) {
            jdbc.update("insert into allocation_template (id, user_id, name, created_at) values (?, ?, ?, ?)", t.id(),
                    userId, t.name(), Timestamp.from(t.createdAt()));
        }
        jdbc.update("delete from allocation_template_line where template_id = ?", t.id());
        for (int i = 0; i < t.lines().size(); i++) {
            Line l = t.lines().get(i);
            jdbc.update("""
                    insert into allocation_template_line (template_id, position, to_type, to_id, amount)
                    values (?, ?, ?, ?, ?)
                    """, t.id(), i, l.toType(), l.toId(), l.amount().amount());
        }
    }

    boolean delete(UUID userId, UUID id) {
        return jdbc.update("delete from allocation_template where id = ? and user_id = ?", id, userId) == 1;
    }
}
