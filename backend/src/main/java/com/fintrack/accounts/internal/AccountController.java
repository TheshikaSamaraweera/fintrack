package com.fintrack.accounts.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountType;
import com.fintrack.accounts.FixedDeposit;
import com.fintrack.accounts.DailyLimits;
import com.fintrack.accounts.LeftoverPolicy;
import com.fintrack.accounts.LimitRule;
import com.fintrack.identity.CurrentUser;
import com.fintrack.ledger.LedgerAccountKind;
import com.fintrack.ledger.LedgerService;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.Amounts;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/accounts")
class AccountController {

    private final AccountService service;
    private final LedgerService ledger;
    private final ProfileApi profiles;

    AccountController(AccountService service, LedgerService ledger, ProfileApi profiles) {
        this.service = service;
        this.ledger = ledger;
        this.profiles = profiles;
    }

    /** {@code ratePct}: percent per year, e.g. "10.50". Dates are YYYY-MM-DD. */
    record FdRequest(String principal, String ratePct, String startDate, String maturityDate, Boolean autoRenew) {

        FixedDeposit parse(Validation v) {
            Money principal = Amounts.positive("fd.principal", this.principal, v.errors());
            java.math.BigDecimal rate = null;
            try {
                rate = ratePct == null || ratePct.isBlank() ? null : new java.math.BigDecimal(ratePct.strip());
            } catch (NumberFormatException e) {
                // reported below
            }
            if (rate == null || rate.signum() < 0 || rate.compareTo(java.math.BigDecimal.valueOf(100)) > 0
                    || rate.stripTrailingZeros().scale() > 2) {
                v.reject("fd.ratePct", "Use a yearly rate between 0 and 100, like 10.50");
                rate = null;
            }
            LocalDate start = date(v, "fd.startDate", startDate);
            LocalDate maturity = date(v, "fd.maturityDate", maturityDate);
            if (start != null && maturity != null && !maturity.isAfter(start)) {
                v.reject("fd.maturityDate", "Must be after the start date");
            }
            if (principal == null || rate == null || start == null || maturity == null || v.has("fd.maturityDate")) {
                return null;
            }
            return new FixedDeposit(principal, rate.setScale(2), start, maturity, Boolean.TRUE.equals(autoRenew));
        }

        private static LocalDate date(Validation v, String field, String raw) {
            if (raw == null || raw.isBlank()) {
                v.reject(field, "Required");
                return null;
            }
            try {
                return LocalDate.parse(raw.strip());
            } catch (java.time.format.DateTimeParseException e) {
                v.reject(field, "Use YYYY-MM-DD");
                return null;
            }
        }
    }

    record AccountRequest(String name, String type, String color, String icon, Integer sortOrder,
                          String leftoverPolicy, String leftoverTargetId, FdRequest fd) {

        AccountService.AccountValues parse() {
            Validation v = new Validation();
            String name = v.requiredText("name", this.name, 40);
            AccountType type = v.enumValue("type", AccountType.class, this.type, null);
            String color = v.requiredText("color", this.color, 7);
            String icon = v.requiredText("icon", this.icon, 30);
            LeftoverPolicy policy = v.enumValue("leftoverPolicy", LeftoverPolicy.class, this.leftoverPolicy,
                    LeftoverPolicy.CARRY_FORWARD);
            UUID target = v.uuid("leftoverTargetId", this.leftoverTargetId, false);
            if (sortOrder != null && (sortOrder < 0 || sortOrder > 10_000)) {
                v.reject("sortOrder", "Must be between 0 and 10000");
            }
            FixedDeposit deposit = fd == null ? null : fd.parse(v);
            v.throwIfInvalid();
            return new AccountService.AccountValues(name, type, color, icon, sortOrder, policy, target, deposit);
        }
    }

    /** Display-only figures (SPEC §4.5): simple interest, actual/365. */
    record FdView(Money principal, java.math.BigDecimal ratePct, LocalDate startDate, LocalDate maturityDate,
                  boolean autoRenew, long termDays, Money expectedInterest, Money maturityValue, long daysToMaturity) {

        static FdView of(FixedDeposit fd, LocalDate today) {
            return fd == null ? null : new FdView(fd.principal(), fd.ratePct(), fd.startDate(), fd.maturityDate(),
                    fd.autoRenew(), fd.termDays(), fd.expectedInterest(), fd.maturityValue(), fd.daysToMaturity(today));
        }
    }

    record AccountResponse(UUID id, String name, AccountType type, String color, String icon, int sortOrder,
                           LeftoverPolicy leftoverPolicy, UUID leftoverTargetId, boolean archived, Money balance,
                           Money dailyLimit, FdView fd) {

        static AccountResponse of(AccountInfo a, Money balance, Money dailyLimit, FdView fd) {
            return new AccountResponse(a.id(), a.name(), a.type(), a.color(), a.icon(), a.sortOrder(),
                    a.leftoverPolicy(), a.leftoverTargetId(), a.archived(), balance, dailyLimit, fd);
        }
    }

    record DailyLimitRequest(String amount) {
    }

    record DailyLimitResponse(Money amount, LocalDate effectiveFrom, List<LimitRule> history) {
    }

    @GetMapping
    List<AccountResponse> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        UUID userId = CurrentUser.require();
        LocalDate today = profiles.today(userId);
        Map<UUID, Money> balances = ledger.balances(userId, LedgerAccountKind.ACCOUNT);
        Map<UUID, FixedDeposit> deposits = service.fixedDeposits(userId);
        return service.list(userId, includeArchived).stream()
                .map(a -> AccountResponse.of(a, balances.getOrDefault(a.id(), Money.ZERO),
                        service.dailyLimits(userId, a.id()).on(today).orElse(null),
                        a.type() == AccountType.FIXED_DEPOSIT
                                ? FdView.of(deposits.containsKey(a.id()) ? deposits.get(a.id())
                                : service.fixedDeposit(userId, a.id()).orElse(null), today) : null))
                .toList();
    }

    @PostMapping
    ResponseEntity<AccountResponse> create(@RequestBody AccountRequest request) {
        UUID userId = CurrentUser.require();
        AccountInfo account = service.create(userId, request.parse());
        return ResponseEntity.status(HttpStatus.CREATED).body(response(userId, account));
    }

    @GetMapping("/{id}")
    AccountResponse get(@PathVariable UUID id) {
        return response(CurrentUser.require(), service.require(CurrentUser.require(), id));
    }

    @PutMapping("/{id}")
    AccountResponse update(@PathVariable UUID id, @RequestBody AccountRequest request) {
        UUID userId = CurrentUser.require();
        return response(userId, service.update(userId, id, request.parse()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(CurrentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/daily-limit")
    DailyLimitResponse dailyLimit(@PathVariable UUID id) {
        UUID userId = CurrentUser.require();
        return limitResponse(service.dailyLimits(userId, id), profiles.today(userId));
    }

    @PutMapping("/{id}/daily-limit")
    DailyLimitResponse setDailyLimit(@PathVariable UUID id, @RequestBody DailyLimitRequest request) {
        UUID userId = CurrentUser.require();
        Validation v = new Validation();
        Money amount = Amounts.optionalPositive("amount", request.amount(), v.errors());
        v.throwIfInvalid();
        return limitResponse(service.setDailyLimit(userId, id, amount), profiles.today(userId));
    }

    private AccountResponse response(UUID userId, AccountInfo a) {
        LocalDate today = profiles.today(userId);
        return AccountResponse.of(a, ledger.balance(userId, com.fintrack.ledger.LedgerAccountRef.account(a.id())),
                service.dailyLimits(userId, a.id()).on(today).orElse(null),
                FdView.of(service.fixedDeposit(userId, a.id()).orElse(null), today));
    }

    private static DailyLimitResponse limitResponse(DailyLimits limits, LocalDate today) {
        LocalDate from = limits.rules().stream().map(LimitRule::effectiveFrom)
                .filter(d -> !d.isAfter(today)).reduce((a, b) -> b).orElse(null);
        return new DailyLimitResponse(limits.on(today).orElse(null), from, limits.rules());
    }
}
