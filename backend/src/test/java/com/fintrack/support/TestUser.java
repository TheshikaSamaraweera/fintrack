package com.fintrack.support;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import java.util.List;
import java.util.Map;


/** A registered, onboarded user driving the API through MockMvc. */
public final class TestUser {

    private final MockMvc mvc;
    private final String email;
    private String bearer;

    private TestUser(MockMvc mvc, Api.Login login) {
        this.mvc = mvc;
        this.email = login.email();
        this.bearer = login.bearer();
    }

    public static TestUser onboarded(MockMvc mvc, String zone) throws Exception {
        TestUser user = new TestUser(mvc, Api.register(mvc));
        user.expect(user.post("/api/v1/profile/onboarding", Api.profileJson("Test", "LKR", zone)), 200);
        return user;
    }

    public ResultActions get(String url) throws Exception {
        return perform(() -> auth(MockMvcRequestBuilders.get(url)));
    }

    /** Tests move the clock by days, so the 15-minute access token expires: log in again on 401. */
    private ResultActions perform(java.util.function.Supplier<MockHttpServletRequestBuilder> request) throws Exception {
        ResultActions result = mvc.perform(request.get());
        if (result.andReturn().getResponse().getStatus() == 401) {
            var login = mvc.perform(MockMvcRequestBuilders.post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON).content(Api.credentials(email, "correct-horse-battery")))
                    .andReturn().getResponse();
            bearer = "Bearer " + JsonPath.read(login.getContentAsString(), "$.accessToken");
            result = mvc.perform(request.get());
        }
        return result;
    }

    public ResultActions post(String url, String json) throws Exception {
        return post(url, json, null);
    }

    public ResultActions post(String url, String json, String idempotencyKey) throws Exception {
        return perform(() -> {
            MockHttpServletRequestBuilder req = auth(MockMvcRequestBuilders.post(url))
                    .contentType(MediaType.APPLICATION_JSON).content(json == null ? "{}" : json);
            if (idempotencyKey != null) {
                req.header("Idempotency-Key", idempotencyKey);
            }
            return req;
        });
    }

    public ResultActions put(String url, String json) throws Exception {
        return perform(() -> auth(MockMvcRequestBuilders.put(url))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    public ResultActions delete(String url) throws Exception {
        return perform(() -> auth(MockMvcRequestBuilders.delete(url)));
    }

    public ResultActions deleteJson(String url, String json) throws Exception {
        return perform(() -> auth(MockMvcRequestBuilders.delete(url))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder req) {
        return req.header("Authorization", bearer);
    }

    /** Asserts the status and returns the parsed body. */
    public static DocumentContext expect(ResultActions result, int status) throws Exception {
        var response = result.andReturn().getResponse();
        String body = response.getContentAsString();
        if (response.getStatus() != status) {
            throw new AssertionError("expected " + status + " but was " + response.getStatus() + ": " + body);
        }
        return JsonPath.parse(body.isEmpty() ? "{}" : body);
    }

    public DocumentContext ok(String url) throws Exception {
        return expect(get(url), 200);
    }

    // ---- domain shortcuts -------------------------------------------------------------------------------------

    public static String json(Object... keyValues) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < keyValues.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            Object v = keyValues[i + 1];
            sb.append('"').append(keyValues[i]).append("\":");
            if (v == null || v instanceof Boolean || v instanceof Number) {
                sb.append(v);
            } else {
                sb.append('"').append(v.toString().replace("\"", "\\\"")).append('"');
            }
        }
        return sb.append('}').toString();
    }

    public String account(String name, String type) throws Exception {
        return account(name, type, "CARRY_FORWARD", null);
    }

    public String account(String name, String type, String policy, String targetId) throws Exception {
        return expect(post("/api/v1/accounts", json("name", name, "type", type, "color", "#0f766e", "icon", "wallet",
                "leftoverPolicy", policy, "leftoverTargetId", targetId)), 201).read("$.id");
    }

    public String incomeSource() throws Exception {
        return expect(post("/api/v1/income-sources", json("name", "Salary", "type", "SALARY", "expectedAmount",
                "150000.00", "recurrence", "MONTHLY", "dayOfMonth", 25)), 201).read("$.id");
    }

    public void income(String amount) throws Exception {
        expect(post("/api/v1/incomes", json("incomeSourceId", incomeSource(), "amount", amount)), 201);
    }

    public void allocate(String accountId, String amount) throws Exception {
        expect(post("/api/v1/allocations", json("toType", "ACCOUNT", "toId", accountId, "amount", amount)), 201);
    }

    public void limit(String accountId, String amount) throws Exception {
        expect(put("/api/v1/accounts/" + accountId + "/daily-limit", json("amount", amount)), 200);
    }

    public String category(String name) throws Exception {
        List<Map<String, Object>> all = ok("/api/v1/categories").read("$[?(@.name == '" + name + "')]");
        return (String) all.get(0).get("id");
    }

    /** Records an expense now (or at {@code occurredAt}, ISO with offset) and returns its id. */
    public String expense(String accountId, String amount, String occurredAt) throws Exception {
        return expense(accountId, amount, occurredAt, false);
    }

    public String expense(String accountId, String amount, String occurredAt, boolean excluded) throws Exception {
        return expect(post("/api/v1/expenses", json("accountId", accountId, "amount", amount, "categoryId",
                category("Food"), "occurredAt", occurredAt, "excludedFromLimit", excluded)), 201).read("$.id");
    }

    public String balance(String accountId) throws Exception {
        return ok("/api/v1/accounts/" + accountId).read("$.balance");
    }

    public String pool() throws Exception {
        return ok("/api/v1/pool").read("$.balance");
    }

    public DocumentContext overview(String accountId) throws Exception {
        return ok("/api/v1/accounts/" + accountId + "/overview");
    }

    public String goal(String name, String target) throws Exception {
        return expect(post("/api/v1/goals", json("name", name, "icon", "target", "targetAmount", target)), 201)
                .read("$.id");
    }

    /** @param from "pool" or an account id */
    public void contribute(String goalId, String from, String amount) throws Exception {
        expect(post("/api/v1/goals/" + goalId + "/contributions", json("from", from, "amount", amount)), 201);
    }

    public void withdraw(String goalId, String to, String amount) throws Exception {
        expect(post("/api/v1/goals/" + goalId + "/withdrawals", json("to", to, "amount", amount)), 201);
    }

    /** An expense in a named category. */
    public String expense(String accountId, String category, String amount, String occurredAt) throws Exception {
        return expect(post("/api/v1/expenses", json("accountId", accountId, "amount", amount, "categoryId",
                category(category), "occurredAt", occurredAt)), 201).read("$.id");
    }

    public void tick() throws Exception {
        mvc.perform(MockMvcRequestBuilders.post("/internal/jobs/tick").header("X-Job-Token", "test-job-token"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted());
    }

    public List<String> notificationTypes() throws Exception {
        return ok("/api/v1/notifications").read("$.items[*].type");
    }
}
