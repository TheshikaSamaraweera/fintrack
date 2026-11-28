package com.fintrack.budgeting.internal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Per-user Postgres advisory lock, transaction-scoped (released at commit/rollback, works through a
 * transaction-mode pooler). Re-entrant within one transaction. Serializes a user's ledger writes and
 * period closes, so "check balance, then post" can't race.
 */
@Component
public class UserWriteLock {

    private final JdbcTemplate jdbc;

    UserWriteLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Blocks until the lock is held. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID userId) {
        jdbc.queryForObject("select pg_advisory_xact_lock(?)::text", String.class, key(userId));
    }

    /** @return false if another transaction holds it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryLock(UUID userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select pg_try_advisory_xact_lock(?)", Boolean.class, key(userId)));
    }

    private static long key(UUID userId) {
        return userId.getMostSignificantBits() ^ userId.getLeastSignificantBits();
    }
}
