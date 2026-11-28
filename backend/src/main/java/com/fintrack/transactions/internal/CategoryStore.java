package com.fintrack.transactions.internal;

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
class CategoryStore {

    /** SPEC §4.18, with an icon each. */
    static final List<String[]> DEFAULTS = List.of(
            new String[]{"Food", "utensils"}, new String[]{"Groceries", "cart"}, new String[]{"Transport", "bus"},
            new String[]{"Fuel", "fuel"}, new String[]{"Bills & Utilities", "bolt"}, new String[]{"Rent", "home"},
            new String[]{"Shopping", "bag"}, new String[]{"Health", "heart"}, new String[]{"Entertainment", "film"},
            new String[]{"Education", "book"}, new String[]{"Family", "users"}, new String[]{"Gifts", "gift"},
            new String[]{"Personal Care", "sparkles"}, new String[]{"Travel", "plane"}, new String[]{"Other", "dots"});

    record Category(UUID id, UUID userId, String name, String icon, int sortOrder, boolean archived) {
    }

    /** A category plus how often it was used recently (for "most used first" chips). */
    record CategoryUsage(Category category, int recentUses, LocalDate lastUsed) {
    }

    private static final RowMapper<Category> MAPPER = (rs, i) -> new Category(rs.getObject("id", UUID.class),
            rs.getObject("user_id", UUID.class), rs.getString("name"), rs.getString("icon"), rs.getInt("sort_order"),
            rs.getBoolean("archived"));

    private final JdbcTemplate jdbc;

    CategoryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean hasAny(UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists (select 1 from category where user_id = ?)",
                Boolean.class, userId));
    }

    Optional<Category> find(UUID userId, UUID id) {
        return jdbc.query("select * from category where id = ? and user_id = ?", MAPPER, id, userId).stream().findFirst();
    }

    List<CategoryUsage> list(UUID userId, boolean includeArchived, LocalDate usageSince) {
        return jdbc.query("""
                select c.*, count(e.journal_id) as uses, max(e.business_date) as last_used
                from category c
                left join expense_detail e on e.category_id = c.id and e.user_id = c.user_id
                     and e.reversed_at is null and e.business_date >= ?
                where c.user_id = ?""" + (includeArchived ? "" : " and not c.archived") + """
                 group by c.id
                 order by c.sort_order, c.name
                """, (rs, i) -> new CategoryUsage(MAPPER.mapRow(rs, i), rs.getInt("uses"),
                rs.getDate("last_used") == null ? null : rs.getDate("last_used").toLocalDate()),
                Date.valueOf(usageSince), userId);
    }

    boolean nameTaken(UUID userId, String name, UUID exceptId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (select 1 from category where user_id = ? and not archived and lower(name) = lower(?)
                               and id <> ?)
                """, Boolean.class, userId, name, exceptId == null ? new UUID(0, 0) : exceptId));
    }

    boolean used(UUID userId, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from expense_detail where user_id = ? and category_id = ?)",
                Boolean.class, userId, id));
    }

    int nextSortOrder(UUID userId) {
        Integer max = jdbc.queryForObject("select coalesce(max(sort_order), -1) from category where user_id = ?",
                Integer.class, userId);
        return max == null ? 0 : max + 1;
    }

    void insert(Category c, Instant now) {
        jdbc.update("insert into category (id, user_id, name, icon, sort_order, archived, created_at) values (?, ?, ?, ?, ?, ?, ?)",
                c.id(), c.userId(), c.name(), c.icon(), c.sortOrder(), c.archived(), Timestamp.from(now));
    }

    void update(Category c) {
        jdbc.update("update category set name = ?, icon = ?, sort_order = ?, archived = ? where id = ? and user_id = ?",
                c.name(), c.icon(), c.sortOrder(), c.archived(), c.id(), c.userId());
    }

    void delete(UUID userId, UUID id) {
        jdbc.update("delete from category where id = ? and user_id = ?", id, userId);
    }
}
