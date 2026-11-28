package com.fintrack.accounts.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountType;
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

    record AccountRequest(String name, String type, String color, String icon, Integer sortOrder,
                          String leftoverPolicy, String leftoverTargetId) {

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
            v.throwIfInvalid();
            return new AccountService.AccountValues(name, type, color, icon, sortOrder, policy, target);
        }
    }

    record AccountResponse(UUID id, String name, AccountType type, String color, String icon, int sortOrder,
                           LeftoverPolicy leftoverPolicy, UUID leftoverTargetId, boolean archived, Money balance,
                           Money dailyLimit) {

        static AccountResponse of(AccountInfo a, Money balance, Money dailyLimit) {
            return new AccountResponse(a.id(), a.name(), a.type(), a.color(), a.icon(), a.sortOrder(),
                    a.leftoverPolicy(), a.leftoverTargetId(), a.archived(), balance, dailyLimit);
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
        return service.list(userId, includeArchived).stream()
                .map(a -> AccountResponse.of(a, balances.getOrDefault(a.id(), Money.ZERO),
                        service.dailyLimits(userId, a.id()).on(today).orElse(null)))
                .toList();
    }

    @PostMapping
    ResponseEntity<AccountResponse> create(@RequestBody AccountRequest request) {
        UUID userId = CurrentUser.require();
        AccountInfo account = service.create(userId, request.parse());
        return ResponseEntity.status(HttpStatus.CREATED).body(AccountResponse.of(account, Money.ZERO, null));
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
        return AccountResponse.of(a, ledger.balance(userId, com.fintrack.ledger.LedgerAccountRef.account(a.id())),
                service.dailyLimits(userId, a.id()).on(profiles.today(userId)).orElse(null));
    }

    private static DailyLimitResponse limitResponse(DailyLimits limits, LocalDate today) {
        LocalDate from = limits.rules().stream().map(LimitRule::effectiveFrom)
                .filter(d -> !d.isAfter(today)).reduce((a, b) -> b).orElse(null);
        return new DailyLimitResponse(limits.on(today).orElse(null), from, limits.rules());
    }
}
