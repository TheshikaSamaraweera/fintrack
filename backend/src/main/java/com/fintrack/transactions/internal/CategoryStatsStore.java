package com.fintrack.transactions.internal;

import com.fintrack.transactions.CategoryClassifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reads the word statistics the nightly ml-batch job learns from the user's notes. The API never writes them. */
@Repository
class CategoryStatsStore {

    private final JdbcTemplate jdbc;

    CategoryStatsStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The user's priors, per-category totals and vocabulary size, with counts for {@code tokens} only. */
    CategoryClassifier.Stats stats(UUID userId, List<String> tokens) {
        Map<UUID, Integer> priors = new HashMap<>();
        jdbc.query("select category_id, docs from category_prior where user_id = ?",
                rs -> {
                    priors.put(rs.getObject(1, UUID.class), rs.getInt(2));
                }, userId);
        Map<UUID, Integer> totals = new HashMap<>();
        jdbc.query("select category_id, sum(count) from category_token_stats where user_id = ? group by category_id",
                rs -> {
                    totals.put(rs.getObject(1, UUID.class), rs.getInt(2));
                }, userId);
        Integer vocabulary = jdbc.queryForObject(
                "select count(distinct token) from category_token_stats where user_id = ?", Integer.class, userId);
        Map<String, Map<UUID, Integer>> counts = new HashMap<>();
        if (!tokens.isEmpty()) {
            jdbc.query("select token, category_id, count from category_token_stats where user_id = ?"
                            + " and token = any (?)", rs -> {
                        counts.computeIfAbsent(rs.getString(1), k -> new HashMap<>())
                                .put(rs.getObject(2, UUID.class), rs.getInt(3));
                    }, userId, tokens.toArray(String[]::new));
        }
        return new CategoryClassifier.Stats(priors, totals, vocabulary == null ? 0 : vocabulary, counts);
    }
}
