package com.fintrack.transactions;

import com.fintrack.support.IntegrationTest;
import com.fintrack.support.TestUser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static com.fintrack.support.TestUser.expect;
import static com.fintrack.support.TestUser.json;
import static org.assertj.core.api.Assertions.assertThat;

/** SPEC §4.16 CSV export. */
class ExportApiTest extends IntegrationTest {

    @Test
    void exportsLiveExpensesSafely() throws Exception {
        TestUser user = TestUser.onboarded(mvc, "Asia/Colombo");
        String acc = user.account("Daily, cash", "SPENDING");
        expect(user.post("/api/v1/expenses", json("accountId", acc, "amount", "120.50", "categoryId",
                user.category("Food"), "note", "=HYPERLINK(\"http://x\")", "occurredAt", "2026-11-24T08:15:00+05:30")),
                201);
        String edited = user.expense(acc, "10.00", "2026-11-24T09:00:00+05:30");
        expect(user.put("/api/v1/expenses/" + edited, json("accountId", acc, "amount", "11.00", "categoryId",
                user.category("Transport"), "occurredAt", "2026-11-24T09:00:00+05:30")), 200);
        String deleted = user.expense(acc, "99.00", null);
        expect(user.delete("/api/v1/expenses/" + deleted), 204);
        TestUser other = TestUser.onboarded(mvc, "Asia/Colombo");
        other.expense(other.account("Theirs", "SPENDING"), "1.00", null); // never in this user's export

        var response = user.get("/api/v1/export/transactions.csv?from=2026-11-01&to=2026-11-30").andReturn()
                .getResponse();
        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).startsWith("text/csv");
        assertThat(response.getHeader("Content-Disposition"))
                .contains("fintrack-expenses-2026-11-01-to-2026-11-30.csv");
        String csv = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        String[] lines = csv.substring(1).split("\r\n");
        assertThat(csv).startsWith("﻿");
        assertThat(lines).hasSize(3);
        assertThat(lines[0]).isEqualTo("date,time,account,category,amount,note,excluded_from_limit,id");
        assertThat(lines[1]).startsWith("2026-11-24,08:15,\"Daily, cash\",Food,120.50,\"'=HYPERLINK(\"\"http://x\"\")\",false,");
        assertThat(lines[2]).startsWith("2026-11-24,09:00,\"Daily, cash\",Transport,11.00,,false,");

        expect(user.get("/api/v1/export/transactions.csv?from=2026-11-30&to=2026-11-01"), 400);
        expect(user.get("/api/v1/export/transactions.csv?from=2025-01-01&to=2026-11-30"), 400);
    }
}
