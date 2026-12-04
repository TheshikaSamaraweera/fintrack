package com.fintrack.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fintrack.shared.TimeTravel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Local demo data (SPEC §12): a demo user with 100 days of realistic history (enough for the nightly ML
 * jobs: the anomaly model needs 90), built by moving the clock one
 * day at a time and using the public HTTP API, so day/week/month closes, sweeps, anomalies and summaries
 * are produced by the real code paths.
 *
 * <p>Runs on startup only with the {@code local} profile, {@code app.demo.enabled=true} and a movable clock
 * (checked at runtime: native AOT freezes profile conditions). Skipped if the demo user already exists.
 */
@Component
public class DemoSeeder {

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);

    public static final int DAYS = 100;
    public static final ZoneId ZONE = ZoneId.of("Asia/Colombo");

    private final Clock clock;
    private final Environment env;
    private final ObjectMapper json;

    DemoSeeder(Clock clock, Environment env, ObjectMapper json) {
        this.clock = clock;
        this.env = env;
        this.json = json;
    }

    public record Result(String email, LocalDate firstDay, LocalDate lastDay, int expenses, boolean created) {
    }

    @EventListener(ApplicationReadyEvent.class)
    void onReady() {
        if (!env.matchesProfiles("local") || !env.getProperty("app.demo.enabled", Boolean.class, false)
                || !(clock instanceof TimeTravel)) {
            return;
        }
        String port = env.getProperty("local.server.port", "8080");
        try {
            Result r = seed("http://localhost:" + port, env.getProperty("app.demo.email", "demo@fintrack.local"),
                    env.getProperty("app.demo.password", "demo-password-123"));
            if (r.created()) {
                log.info("Demo data: {} with {} expenses from {} to {}", r.email(), r.expenses(), r.firstDay(),
                        r.lastDay());
            }
        } catch (RuntimeException e) {
            log.warn("Demo seeding failed: {}", e.getMessage());
        }
    }

    /** Seeds through the API at {@code baseUrl}. The clock must implement {@link TimeTravel}. */
    public Result seed(String baseUrl, String email, String password) {
        if (!(clock instanceof TimeTravel travel)) {
            throw new IllegalStateException("Demo seeding needs a movable clock (local profile)");
        }
        Client api = new Client(RestClient.builder().baseUrl(baseUrl).build(), email, password);
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZONE);
        LocalDate first = today.minusDays(DAYS);
        LocalDate last = today.minusDays(1);
        if (api.tryLogin()) {
            return new Result(email, first, last, 0, false);
        }
        int expenses = 0;
        try {
            travel.travelTo(at(first, 9));
            Ids ids = setUp(api);
            for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
                travel.travelTo(at(day, 9));
                morning(api, ids, day, first);
                travel.travelTo(at(day, 20));
                expenses += spend(api, ids, day, today);
            }
        } finally {
            travel.returnToPresent();
        }
        api.send(HttpMethod.GET, "/api/v1/accounts", null); // catch up: closes yesterday
        return new Result(email, first, last, expenses, true);
    }

    private record Ids(String daily, String family, String savings, String goal, String salary, String template,
                       String electricity, Map<String, String> categories) {
    }

    private Ids setUp(Client api) {
        api.register();
        api.send(HttpMethod.POST, "/api/v1/profile/onboarding", Map.of("displayName", "Demo", "currency", "LKR",
                "timeZone", ZONE.getId(), "weekStart", "MONDAY", "locale", "en-LK"));
        String salary = api.send(HttpMethod.POST, "/api/v1/income-sources", Map.of("name", "Salary", "type", "SALARY",
                "expectedAmount", "180000.00", "recurrence", "MONTHLY", "dayOfMonth", 25)).get("id").asText();
        String daily = account(api, "Daily spending", "SPENDING", "#0f766e", "wallet");
        String family = account(api, "Family", "FAMILY", "#7c3aed", "users");
        String savings = account(api, "Savings", "SAVINGS", "#2563eb", "piggy");
        api.send(HttpMethod.PUT, "/api/v1/accounts/" + daily + "/daily-limit", Map.of("amount", "2500.00"));
        api.send(HttpMethod.PUT, "/api/v1/accounts/" + family + "/daily-limit", Map.of("amount", "2000.00"));
        String goal = api.send(HttpMethod.POST, "/api/v1/goals", Map.of("name", "Emergency fund", "icon", "piggy",
                "targetAmount", "150000.00", "targetDate", LocalDate.ofInstant(clock.instant(), ZONE).plusMonths(12)
                        .toString())).get("id").asText();
        Map<String, String> categories = new HashMap<>();
        for (JsonNode c : api.send(HttpMethod.GET, "/api/v1/categories", null)) {
            categories.put(c.get("name").asText(), c.get("id").asText());
        }
        String template = api.send(HttpMethod.POST, "/api/v1/allocation-templates", Map.of("name", "Usual split",
                "lines", List.of(line("ACCOUNT", daily, "75000.00"), line("ACCOUNT", family, "60000.00"),
                        line("ACCOUNT", savings, "20000.00"), line("GOAL", goal, "10000.00")))).get("id").asText();
        String electricity = bill(api, "Electricity", family, categories.get("Bills & Utilities"), "9000.00", 5);
        // Left unanswered, so this month's is waiting on Home (earlier months end up missed).
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZONE).plusDays(DAYS);
        // Due yesterday, or today on the 1st, so it's always this month's (a past month's would be missed).
        bill(api, "Internet", daily, categories.get("Bills & Utilities"), "2990.00",
                today.getDayOfMonth() == 1 ? 1 : today.minusDays(1).getDayOfMonth());
        api.send(HttpMethod.POST, "/api/v1/accounts", Map.of("name", "BOC fixed deposit", "type", "FIXED_DEPOSIT",
                "color", "#b45309", "icon", "lock", "leftoverPolicy", "CARRY_FORWARD", "fd", Map.of(
                        "principal", "250000.00", "ratePct", "9.25", "startDate", today.minusYears(1).plusDays(5)
                                .toString(), "maturityDate", today.plusDays(5).toString(), "autoRenew", false)));
        return new Ids(daily, family, savings, goal, salary, template, electricity, categories);
    }

    private static Map<String, String> line(String type, String id, String amount) {
        return Map.of("toType", type, "toId", id, "amount", amount);
    }

    private static String bill(Client api, String name, String account, String category, String amount, int day) {
        return api.send(HttpMethod.POST, "/api/v1/recurring-expenses", Map.of("name", name, "accountId", account,
                "categoryId", category, "amount", amount, "dayOfMonth", day)).get("id").asText();
    }

    private static String account(Client api, String name, String type, String color, String icon) {
        return api.send(HttpMethod.POST, "/api/v1/accounts", Map.of("name", name, "type", type, "color", color,
                "icon", icon, "leftoverPolicy", "CARRY_FORWARD")).get("id").asText();
    }

    /**
     * Income on the first day and every 25th; allocations on the first day and every 1st. When the history
     * starts after the 25th, that month's salary is already in hand too, so the next 1st can be allocated.
     */
    private static void morning(Client api, Ids ids, LocalDate day, LocalDate first) {
        int salaries = day.equals(first) ? (first.getDayOfMonth() > 25 ? 2 : 1) : day.getDayOfMonth() == 25 ? 1 : 0;
        for (int i = 0; i < salaries; i++) {
            api.send(HttpMethod.POST, "/api/v1/incomes", Map.of("incomeSourceId", ids.salary(), "amount", "180000.00"));
        }
        if (day.equals(first) || day.getDayOfMonth() == 1) {
            api.send(HttpMethod.POST, "/api/v1/allocation-templates/" + ids.template() + "/apply", Map.of());
        }
        // The electricity bill is confirmed the morning it's due.
        for (JsonNode due : api.send(HttpMethod.GET, "/api/v1/recurring-dues", null)) {
            if (due.get("recurringId").asText().equals(ids.electricity())) {
                api.send(HttpMethod.POST, "/api/v1/recurring-dues/" + due.get("id").asText() + "/confirm", Map.of());
            }
        }
        // On Sundays accept the saved-money prompts still open for the daily account; leave the family ones.
        if (day.getDayOfWeek() == DayOfWeek.SUNDAY) {
            for (JsonNode s : api.send(HttpMethod.GET, "/api/v1/sweep-suggestions", null)) {
                if (s.get("accountId").asText().equals(ids.daily())) {
                    api.send(HttpMethod.POST, "/api/v1/sweep-suggestions/" + s.get("id").asText() + "/accept",
                            Map.of());
                }
            }
        }
    }

    private static final String[] WEEKDAY_FOOD = {"lunch", "rice and curry", "kottu", "coffee", "dinner",
            "බත් පැකට්", "string hoppers", "lunch packet"};
    private static final String[] WEEKEND_FOOD = {"dinner out", "hoppers", "pizza", "biriyani", "family lunch"};
    private static final String[] TRANSPORT = {"bus fare", "PickMe", "train ticket", "tuk to office"};
    private static final String[] GROCERIES = {"Keells", "Cargills", "vegetables", "Arpico", "fish and veg"};
    private static final String[] ENTERTAINMENT = {"movie", "Netflix", "bowling"};

    /**
     * Weekday/weekend patterns with a fixed seed and notes (so the category model has words to learn), plus
     * deliberate spikes near the end so recent anomalies exist: Food on the last Saturday (daily rule), a
     * one-off Shopping day, concert tickets three days ago, and a Transport-heavy last week (weekly rule).
     */
    private static int spend(Client api, Ids ids, LocalDate day, LocalDate today) {
        Random random = new Random(day.toEpochDay());
        boolean weekend = day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
        LocalDate lastSaturday = today.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.SATURDAY));
        LocalDate lastWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        boolean transportWeek = !day.isBefore(lastWeekStart) && day.isBefore(lastWeekStart.plusDays(7));
        Map<String, Integer> daily = new LinkedHashMap<>();
        Map<String, String> notes = new HashMap<>();
        daily.put("Food", day.equals(lastSaturday) ? 3600 : weekend ? between(random, 1000, 1400) : between(random, 550, 850));
        notes.put("Food", pick(random, weekend ? WEEKEND_FOOD : WEEKDAY_FOOD));
        if (!weekend) {
            daily.put("Transport", transportWeek ? between(random, 650, 800) : between(random, 250, 400));
            notes.put("Transport", pick(random, TRANSPORT));
        }
        if (day.getDayOfWeek() == DayOfWeek.SATURDAY && random.nextInt(10) < 4) {
            daily.put("Entertainment", between(random, 600, 1200));
            notes.put("Entertainment", pick(random, ENTERTAINMENT));
        }
        if (day.equals(today.minusDays(3))) {
            daily.put("Entertainment", 2400);
            notes.put("Entertainment", "concert tickets");
        }
        if (day.equals(today.minusDays(16))) {
            daily.put("Shopping", 4200);
            notes.put("Shopping", "shoes at Odel");
        }
        int count = 0;
        for (Map.Entry<String, Integer> e : daily.entrySet()) {
            count += expense(api, ids, ids.daily(), e.getKey(), e.getValue(), false, notes.get(e.getKey()));
        }
        int groceries = day.getDayOfWeek() == DayOfWeek.SUNDAY ? between(random, 3000, 4000) : between(random, 700, 1500);
        count += expense(api, ids, ids.family(), "Groceries", groceries, false, pick(random, GROCERIES));
        if (day.getDayOfMonth() == 5) {
            count++; // the electricity bill, confirmed in the morning
        }
        return count;
    }

    private static int expense(Client api, Ids ids, String account, String category, int amount, boolean excluded,
                               String note) {
        api.send(HttpMethod.POST, "/api/v1/expenses", Map.of("accountId", account, "amount", amount + ".00",
                "categoryId", ids.categories().get(category), "excludedFromLimit", excluded, "note", note));
        return 1;
    }

    private static String pick(Random random, String[] options) {
        return options[random.nextInt(options.length)];
    }

    private static int between(Random random, int min, int max) {
        return (min + random.nextInt(max - min + 1)) / 10 * 10;
    }

    private static Instant at(LocalDate day, int hour) {
        return day.atTime(LocalTime.of(hour, 0)).atZone(ZONE).toInstant();
    }

    /** Minimal JSON client; logs in again when the (clock-moved) access token expires. */
    private final class Client {

        private final RestClient http;
        private final String email;
        private final String password;
        private String token;

        Client(RestClient http, String email, String password) {
            this.http = http;
            this.email = email;
            this.password = password;
        }

        boolean tryLogin() {
            ResponseEntity<String> r = exchange(HttpMethod.POST, "/api/v1/auth/login",
                    Map.of("email", email, "password", password), false);
            if (r.getStatusCode().is2xxSuccessful()) {
                token = read(r.getBody()).get("accessToken").asText();
                return true;
            }
            return false;
        }

        void register() {
            ResponseEntity<String> r = exchange(HttpMethod.POST, "/api/v1/auth/register",
                    Map.of("email", email, "password", password), false);
            check(HttpMethod.POST, "/api/v1/auth/register", r);
            token = read(r.getBody()).get("accessToken").asText();
        }

        JsonNode send(HttpMethod method, String path, Object body) {
            ResponseEntity<String> r = exchange(method, path, body, true);
            if (r.getStatusCode().value() == 401 && tryLogin()) {
                r = exchange(method, path, body, true);
            }
            check(method, path, r);
            return r.getBody() == null || r.getBody().isBlank() ? NullNode.getInstance() : read(r.getBody());
        }

        private ResponseEntity<String> exchange(HttpMethod method, String path, Object body, boolean auth) {
            RestClient.RequestBodySpec spec = http.method(method).uri(path).contentType(MediaType.APPLICATION_JSON);
            if (auth) {
                spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            }
            if (method == HttpMethod.POST && path.equals("/api/v1/expenses")) {
                spec.header("Idempotency-Key", UUID.randomUUID().toString());
            }
            if (body != null) {
                spec.body(write(body));
            }
            return spec.exchange((req, res) -> ResponseEntity.status(res.getStatusCode())
                    .body(new String(res.getBody().readAllBytes(), StandardCharsets.UTF_8)));
        }

        private void check(HttpMethod method, String path, ResponseEntity<String> r) {
            if (r.getStatusCode().isError()) {
                throw new IllegalStateException(method + " " + path + " → " + r.getStatusCode().value() + ": "
                        + r.getBody());
            }
        }
    }

    private JsonNode read(String body) {
        try {
            return json.readTree(body);
        } catch (IOException e) {
            throw new IllegalStateException("Bad JSON from the API", e);
        }
    }

    private String write(Object body) {
        try {
            return json.writeValueAsString(body);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
