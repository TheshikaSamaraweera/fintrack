package com.fintrack.accounts.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountType;
import com.fintrack.accounts.FixedDeposit;
import com.fintrack.accounts.LeftoverPolicy;
import com.fintrack.accounts.LimitRule;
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
class AccountStore {

    private static final String COLUMNS = "id, user_id, name, type, color, icon, sort_order, leftover_policy, "
            + "leftover_target_id, archived, created_at";

    private static final RowMapper<AccountInfo> MAPPER = (rs, i) -> new AccountInfo(
            rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class), rs.getString("name"),
            AccountType.valueOf(rs.getString("type")), rs.getString("color"), rs.getString("icon"),
            rs.getInt("sort_order"), LeftoverPolicy.valueOf(rs.getString("leftover_policy")),
            rs.getObject("leftover_target_id", UUID.class), rs.getBoolean("archived"),
            rs.getTimestamp("created_at").toInstant());

    private final JdbcTemplate jdbc;

    AccountStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<AccountInfo> find(UUID userId, UUID id) {
        return jdbc.query("select " + COLUMNS + " from account where id = ? and user_id = ?", MAPPER, id, userId)
                .stream().findFirst();
    }

    List<AccountInfo> list(UUID userId, boolean includeArchived) {
        return jdbc.query("select " + COLUMNS + " from account where user_id = ?"
                        + (includeArchived ? "" : " and not archived") + " order by sort_order, created_at, id",
                MAPPER, userId);
    }

    boolean nameTaken(UUID userId, String name, UUID exceptId) {
        Boolean taken = jdbc.queryForObject("""
                select exists (select 1 from account where user_id = ? and not archived
                               and lower(name) = lower(?) and id <> ?)
                """, Boolean.class, userId, name, exceptId == null ? new UUID(0, 0) : exceptId);
        return Boolean.TRUE.equals(taken);
    }

    int nextSortOrder(UUID userId) {
        Integer max = jdbc.queryForObject("select coalesce(max(sort_order), -1) from account where user_id = ?",
                Integer.class, userId);
        return max == null ? 0 : max + 1;
    }

    void insert(AccountInfo a) {
        jdbc.update("insert into account (" + COLUMNS + ") values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                a.id(), a.userId(), a.name(), a.type().name(), a.color(), a.icon(), a.sortOrder(),
                a.leftoverPolicy().name(), a.leftoverTargetId(), a.archived(), Timestamp.from(a.createdAt()));
    }

    void update(AccountInfo a) {
        jdbc.update("""
                        update account set name = ?, type = ?, color = ?, icon = ?, sort_order = ?, leftover_policy = ?,
                                           leftover_target_id = ?, archived = ?
                        where id = ? and user_id = ?
                        """, a.name(), a.type().name(), a.color(), a.icon(), a.sortOrder(), a.leftoverPolicy().name(),
                a.leftoverTargetId(), a.archived(), a.id(), a.userId());
    }

    void delete(UUID userId, UUID id) {
        jdbc.update("delete from account where id = ? and user_id = ?", id, userId);
    }

    /** Accounts that sweep into {@code targetId} fall back to carrying forward when the target goes away. */
    void clearSweepTarget(UUID userId, UUID targetId) {
        jdbc.update("""
                update account set leftover_policy = 'CARRY_FORWARD', leftover_target_id = null
                where user_id = ? and leftover_target_id = ?
                """, userId, targetId);
    }

    List<LimitRule> limitRules(UUID accountId) {
        return jdbc.query("select amount, effective_from from daily_limit_rule where account_id = ? order by effective_from",
                (rs, i) -> new LimitRule(rs.getBigDecimal(1) == null ? null : Money.of(rs.getBigDecimal(1)),
                        rs.getDate(2).toLocalDate()), accountId);
    }

    /** Changing the limit twice on the same day keeps only the latest amount for that day. */
    void upsertLimitRule(UUID accountId, Money amount, LocalDate effectiveFrom, Instant now) {
        jdbc.update("""
                        insert into daily_limit_rule (id, account_id, amount, effective_from, created_at)
                        values (?, ?, ?, ?, ?)
                        on conflict (account_id, effective_from) do update set amount = excluded.amount
                        """, UUID.randomUUID(), accountId, amount == null ? null : amount.amount(),
                Date.valueOf(effectiveFrom), Timestamp.from(now));
    }

    private static final RowMapper<FixedDeposit> FD = (rs, i) -> new FixedDeposit(Money.of(rs.getBigDecimal("principal")),
            rs.getBigDecimal("interest_rate"), rs.getDate("start_date").toLocalDate(),
            rs.getDate("maturity_date").toLocalDate(), rs.getBoolean("auto_renew"));

    Optional<FixedDeposit> fixedDeposit(UUID accountId) {
        return jdbc.query("select * from fd_details where account_id = ?", FD, accountId).stream().findFirst();
    }

    java.util.Map<UUID, FixedDeposit> fixedDeposits(UUID userId) {
        java.util.Map<UUID, FixedDeposit> out = new java.util.LinkedHashMap<>();
        jdbc.query("""
                select f.* from fd_details f join account a on a.id = f.account_id
                where a.user_id = ? and not a.archived order by f.maturity_date
                """, rs -> {
            out.put(rs.getObject("account_id", UUID.class), FD.mapRow(rs, 0));
        }, userId);
        return out;
    }

    void saveFixedDeposit(UUID accountId, FixedDeposit fd) {
        if (fd == null) {
            jdbc.update("delete from fd_details where account_id = ?", accountId);
            return;
        }
        jdbc.update("""
                        insert into fd_details (account_id, principal, interest_rate, start_date, maturity_date, auto_renew)
                        values (?, ?, ?, ?, ?, ?)
                        on conflict (account_id) do update set principal = excluded.principal,
                            interest_rate = excluded.interest_rate, start_date = excluded.start_date,
                            maturity_date = excluded.maturity_date, auto_renew = excluded.auto_renew
                        """, accountId, fd.principal().amount(), fd.ratePct(), Date.valueOf(fd.startDate()),
                Date.valueOf(fd.maturityDate()), fd.autoRenew());
    }
}
