package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.PeriodStatus;
import com.fintrack.budgeting.PeriodView;
import com.fintrack.identity.CurrentUser;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/periods")
class PeriodController {

    private final PeriodApi periods;
    private final ProfileApi profiles;

    PeriodController(PeriodApi periods, ProfileApi profiles) {
        this.periods = periods;
        this.profiles = profiles;
    }

    /** {@code daysLeft} counts today; 0 for past months. */
    record PeriodResponse(String yearMonth, PeriodStatus status, LocalDate startDate, LocalDate endDate,
                          LocalDate today, long daysLeft) {

        static PeriodResponse of(PeriodView p, LocalDate today) {
            long daysLeft = p.end().isBefore(today) ? 0
                    : ChronoUnit.DAYS.between(p.start().isAfter(today) ? p.start() : today, p.end()) + 1;
            return new PeriodResponse(p.yearMonth().toString(), p.status(), p.start(), p.end(), today, daysLeft);
        }
    }

    @GetMapping("/current")
    PeriodResponse current() {
        UUID userId = CurrentUser.require();
        return PeriodResponse.of(periods.currentMonth(userId), profiles.today(userId));
    }

    @GetMapping("/{yearMonth}")
    PeriodResponse get(@PathVariable String yearMonth) {
        UUID userId = CurrentUser.require();
        PeriodView period = periods.find(userId, parse(yearMonth))
                .orElseThrow(() -> ApiException.notFound("No period for " + yearMonth));
        return PeriodResponse.of(period, profiles.today(userId));
    }

    static YearMonth parse(String raw) {
        try {
            return YearMonth.parse(raw);
        } catch (DateTimeParseException e) {
            throw ApiException.notFound("No period for " + raw);
        }
    }

    /**
     * Manual month close for testing; 404 in prod (SPEC §4.9). Checked at runtime rather than with
     * {@code @Profile}, because the native image fixes bean conditions at build time.
     */
    @RestController
    @RequestMapping("/api/v1/periods")
    static class ManualClose {

        private final PeriodService service;
        private final ProfileApi profiles;
        private final Environment env;

        ManualClose(PeriodService service, ProfileApi profiles, Environment env) {
            this.service = service;
            this.profiles = profiles;
            this.env = env;
        }

        @PostMapping("/{yearMonth}/close")
        PeriodResponse close(@PathVariable String yearMonth) {
            if (env.matchesProfiles("prod")) {
                throw ApiException.notFound("Not found");
            }
            UUID userId = CurrentUser.require();
            return PeriodResponse.of(service.closeEarly(userId, parse(yearMonth)), profiles.today(userId));
        }
    }
}
