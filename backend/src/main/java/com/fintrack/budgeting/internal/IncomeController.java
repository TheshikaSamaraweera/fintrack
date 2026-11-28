package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.internal.IncomeSourceStore.IncomeSource;
import com.fintrack.budgeting.internal.IncomeSourceStore.IncomeType;
import com.fintrack.budgeting.internal.IncomeSourceStore.Recurrence;
import com.fintrack.identity.CurrentUser;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@RestController
class IncomeController {

    private final IncomeSourceStore sources;
    private final MoneyMovements movements;
    private final ProfileApi profiles;
    private final Clock clock;

    IncomeController(IncomeSourceStore sources, MoneyMovements movements, ProfileApi profiles, Clock clock) {
        this.sources = sources;
        this.movements = movements;
        this.profiles = profiles;
        this.clock = clock;
    }

    record IncomeSourceRequest(String name, String type, String expectedAmount, String recurrence, Integer dayOfMonth) {

        IncomeSource parse(UUID id, UUID userId) {
            Validation v = new Validation();
            String name = v.requiredText("name", this.name, 40);
            IncomeType type = v.enumValue("type", IncomeType.class, this.type, IncomeType.OTHER);
            Money expected = Amounts.optionalPositive("expectedAmount", expectedAmount, v.errors());
            Recurrence recurrence = v.enumValue("recurrence", Recurrence.class, this.recurrence, null);
            if (recurrence == Recurrence.MONTHLY && (dayOfMonth == null || dayOfMonth < 1 || dayOfMonth > 31)) {
                v.reject("dayOfMonth", "Pick a day between 1 and 31");
            }
            if (recurrence == Recurrence.ONE_TIME && dayOfMonth != null) {
                v.reject("dayOfMonth", "Only for monthly income");
            }
            v.throwIfInvalid();
            return new IncomeSource(id, userId, name, type, expected, recurrence, dayOfMonth, true);
        }
    }

    record IncomeSourceResponse(UUID id, String name, IncomeType type, Money expectedAmount, Recurrence recurrence,
                                Integer dayOfMonth) {
        static IncomeSourceResponse of(IncomeSource s) {
            return new IncomeSourceResponse(s.id(), s.name(), s.type(), s.expectedAmount(), s.recurrence(), s.dayOfMonth());
        }
    }

    record IncomeRequest(String incomeSourceId, String amount, String date) {
    }

    @GetMapping("/api/v1/income-sources")
    List<IncomeSourceResponse> list() {
        return sources.listActive(CurrentUser.require()).stream().map(IncomeSourceResponse::of).toList();
    }

    @PostMapping("/api/v1/income-sources")
    @Transactional
    ResponseEntity<IncomeSourceResponse> create(@RequestBody IncomeSourceRequest request) {
        UUID userId = CurrentUser.require();
        profiles.requireTimeZone(userId);
        IncomeSource source = request.parse(UUID.randomUUID(), userId);
        sources.insert(source, clock.instant());
        return ResponseEntity.status(HttpStatus.CREATED).body(IncomeSourceResponse.of(source));
    }

    @PutMapping("/api/v1/income-sources/{id}")
    @Transactional
    IncomeSourceResponse update(@PathVariable UUID id, @RequestBody IncomeSourceRequest request) {
        UUID userId = CurrentUser.require();
        sources.findActive(userId, id).orElseThrow(() -> ApiException.notFound("Income source not found"));
        IncomeSource source = request.parse(id, userId);
        sources.update(source);
        return IncomeSourceResponse.of(source);
    }

    @DeleteMapping("/api/v1/income-sources/{id}")
    @Transactional
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        if (sources.deactivate(CurrentUser.require(), id) == 0) {
            throw ApiException.notFound("Income source not found");
        }
        return ResponseEntity.noContent().build();
    }

    /** Record income received (SPEC §4.3): journal INCOME → MAIN_POOL. */
    @PostMapping("/api/v1/incomes")
    ResponseEntity<MoneyMovements.MovementResponse> record(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody IncomeRequest request) {
        MoneyMovements.MovementResponse response = movements.recordIncome(CurrentUser.require(), request, idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
