package com.fintrack.transactions;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static com.fintrack.support.TestUser.expect;
import static org.assertj.core.api.Assertions.assertThat;

/** GET /categories/suggest: the nightly model's word counts, then keywords, then the most used category. */
class CategorySuggestApiTest extends IntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void suggestsFromTheModelThenKeywordsThenMostUsed() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String account = user.account("Daily", "SPENDING");
        user.income("10000.00");
        user.allocate(account, "10000.00");
        UUID userId = jdbc.queryForObject("select user_id from account where id = ?::uuid", UUID.class, account);
        String food = user.category("Food");
        String family = user.category("Family");

        // Before any training: keywords, then the most used category.
        var keyword = user.ok("/api/v1/categories/suggest?note=PickMe%20to%20office");
        assertThat((String) keyword.read("$.categoryId")).isEqualTo(user.category("Transport"));
        assertThat((String) keyword.read("$.source")).isEqualTo("KEYWORD");
        user.expense(account, "Family", "500.00", null);
        var mostUsed = user.ok("/api/v1/categories/suggest?note=something");
        assertThat((String) mostUsed.read("$.categoryId")).isEqualTo(family);
        assertThat((String) mostUsed.read("$.source")).isEqualTo("MOST_USED");
        assertThat((String) user.ok("/api/v1/categories/suggest").read("$.source")).isEqualTo("MOST_USED");

        // The nightly job learned that this user writes "amma" for Family and "kottu" for Food.
        stat(userId, "amma", family, 5);
        stat(userId, "kottu", food, 3);
        prior(userId, family, 5);
        prior(userId, food, 3);
        var model = user.ok("/api/v1/categories/suggest?note=Amma%20medicine");
        assertThat((String) model.read("$.categoryId")).isEqualTo(family);
        assertThat((String) model.read("$.source")).isEqualTo("MODEL");
        assertThat((Double) model.read("$.confidence")).isGreaterThan(0.5);

        // An archived category is never suggested.
        expect(user.delete("/api/v1/categories/" + family), 204);
        var afterArchive = user.ok("/api/v1/categories/suggest?note=amma");
        assertThat((String) afterArchive.read("$.categoryId")).isNotEqualTo(family);
    }

    @Test
    void rejectsLongNotes() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        expect(user.get("/api/v1/categories/suggest?note=" + "a".repeat(201)), 400);
    }

    private void stat(UUID userId, String token, String category, int count) {
        jdbc.update("insert into category_token_stats values (?, ?, ?::uuid, ?)", userId, token, category, count);
    }

    private void prior(UUID userId, String category, int docs) {
        jdbc.update("insert into category_prior values (?, ?::uuid, ?)", userId, category, docs);
    }
}
