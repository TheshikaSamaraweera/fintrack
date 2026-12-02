package com.fintrack.accounts.internal;

import com.fintrack.accounts.AccountInfo;
import com.fintrack.accounts.AccountType;
import com.fintrack.accounts.FixedDeposit;
import com.fintrack.accounts.AccountsApi;
import com.fintrack.accounts.DailyLimits;
import com.fintrack.accounts.GoalDirectory;
import com.fintrack.accounts.LeftoverPolicy;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import com.fintrack.shared.Money;
import com.fintrack.shared.Validation;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
class AccountService implements AccountsApi {

    private static final Pattern COLOR = Pattern.compile("^#[0-9a-fA-F]{6}$");
    private static final Pattern ICON = Pattern.compile("^[a-z0-9-]{1,30}$");

    private final AccountStore store;
    private final LedgerService ledger;
    private final ProfileApi profiles;
    private final GoalDirectory goals;
    private final Clock clock;

    AccountService(AccountStore store, LedgerService ledger, ProfileApi profiles, GoalDirectory goals, Clock clock) {
        this.store = store;
        this.ledger = ledger;
        this.profiles = profiles;
        this.goals = goals;
        this.clock = clock;
    }

    /** {@code fd} is required for FIXED_DEPOSIT accounts and must be null for the others. */
    record AccountValues(String name, AccountType type, String color, String icon, Integer sortOrder,
                         LeftoverPolicy leftoverPolicy, UUID leftoverTargetId, FixedDeposit fd) {
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<AccountInfo> find(UUID userId, UUID accountId) {
        return store.find(userId, accountId);
    }

    @Override
    @Transactional(readOnly = true)
    public AccountInfo requireActive(UUID userId, UUID accountId) {
        return store.find(userId, accountId).filter(a -> !a.archived())
                .orElseThrow(() -> ApiException.notFound("Account not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountInfo> list(UUID userId, boolean includeArchived) {
        return store.list(userId, includeArchived);
    }

    @Override
    @Transactional(readOnly = true)
    public DailyLimits dailyLimits(UUID userId, UUID accountId) {
        require(userId, accountId);
        return new DailyLimits(store.limitRules(accountId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FixedDeposit> fixedDeposit(UUID userId, UUID accountId) {
        require(userId, accountId);
        return store.fixedDeposit(accountId);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<UUID, FixedDeposit> fixedDeposits(UUID userId) {
        return store.fixedDeposits(userId);
    }

    AccountInfo require(UUID userId, UUID accountId) {
        return store.find(userId, accountId).orElseThrow(() -> ApiException.notFound("Account not found"));
    }

    @Transactional
    AccountInfo create(UUID userId, AccountValues v) {
        profiles.requireTimeZone(userId);
        UUID id = UUID.randomUUID();
        validate(userId, id, v);
        AccountInfo account = new AccountInfo(id, userId, v.name(), v.type(), v.color(), v.icon(),
                v.sortOrder() != null ? v.sortOrder() : store.nextSortOrder(userId),
                v.leftoverPolicy(), v.leftoverTargetId(), false, clock.instant());
        store.insert(account);
        store.saveFixedDeposit(id, v.fd());
        return account;
    }

    @Transactional
    AccountInfo update(UUID userId, UUID accountId, AccountValues v) {
        AccountInfo current = requireActive(userId, accountId);
        validate(userId, accountId, v);
        if (v.type() != current.type() && ledger.hasPostings(userId, LedgerAccountRef.account(accountId))) {
            throw ApiException.conflict(ErrorCode.ACCOUNT_TYPE_LOCKED,
                    "The type can't change once the account has transactions");
        }
        AccountInfo updated = new AccountInfo(accountId, userId, v.name(), v.type(), v.color(), v.icon(),
                v.sortOrder() != null ? v.sortOrder() : current.sortOrder(), v.leftoverPolicy(),
                v.leftoverTargetId(), false, current.createdAt());
        store.update(updated);
        store.saveFixedDeposit(accountId, v.fd());
        return updated;
    }

    /**
     * No postings → hard delete. Otherwise archive, which needs a zero balance (SPEC §4.5).
     *
     * @return true if hard-deleted, false if archived
     */
    @Transactional
    boolean delete(UUID userId, UUID accountId) {
        AccountInfo account = require(userId, accountId);
        LedgerAccountRef ref = LedgerAccountRef.account(accountId);
        store.clearSweepTarget(userId, accountId);
        if (!ledger.hasPostings(userId, ref)) {
            store.delete(userId, accountId);
            return true;
        }
        if (account.archived()) {
            return false;
        }
        Money balance = ledger.balance(userId, ref);
        if (!balance.isZero()) {
            throw ApiException.conflict(ErrorCode.ACCOUNT_NOT_EMPTY,
                    "Transfer the remaining balance (" + balance + ") before archiving this account");
        }
        store.update(new AccountInfo(account.id(), userId, account.name(), account.type(), account.color(),
                account.icon(), account.sortOrder(), LeftoverPolicy.CARRY_FORWARD, null, true, account.createdAt()));
        return false;
    }

    /** Sets the limit from today (user's time zone). Past days keep the limit that was in force then. */
    @Transactional
    DailyLimits setDailyLimit(UUID userId, UUID accountId, Money amount) {
        AccountInfo account = requireActive(userId, accountId);
        if (amount != null && !account.type().supportsDailyLimit()) {
            new Validation().reject("amount", "Daily limits are only for spending and family accounts").throwIfInvalid();
        }
        LocalDate today = profiles.today(userId);
        store.upsertLimitRule(accountId, amount, today, clock.instant());
        return new DailyLimits(store.limitRules(accountId));
    }

    private void validate(UUID userId, UUID selfId, AccountValues v) {
        Validation errors = new Validation();
        if (v.name() != null && store.nameTaken(userId, v.name(), selfId)) {
            errors.reject("name", "You already have an account with this name");
        }
        if (v.color() != null && !COLOR.matcher(v.color()).matches()) {
            errors.reject("color", "Must be a hex color like #0f766e");
        }
        if (v.icon() != null && !ICON.matcher(v.icon()).matches()) {
            errors.reject("icon", "Unknown icon");
        }
        if (v.leftoverPolicy() == LeftoverPolicy.SWEEP_TO_ACCOUNT) {
            if (v.leftoverTargetId() == null) {
                errors.reject("leftoverTargetId", "Choose the account to sweep into");
            } else if (v.leftoverTargetId().equals(selfId)
                    || store.find(userId, v.leftoverTargetId()).filter(a -> !a.archived()).isEmpty()) {
                errors.reject("leftoverTargetId", "Choose another active account");
            }
        } else if (v.leftoverPolicy() == LeftoverPolicy.SWEEP_TO_GOAL) {
            if (v.leftoverTargetId() == null) {
                errors.reject("leftoverTargetId", "Choose the goal to sweep into");
            } else if (!goals.isOpen(userId, v.leftoverTargetId())) {
                errors.reject("leftoverTargetId", "Choose an open goal");
            }
        } else if (v.leftoverTargetId() != null) {
            errors.reject("leftoverTargetId", "Only used with SWEEP_TO_ACCOUNT or SWEEP_TO_GOAL");
        }
        if (v.type() == AccountType.FIXED_DEPOSIT && v.fd() == null) {
            errors.reject("fd", "Enter the deposit's principal, rate and dates");
        } else if (v.type() != AccountType.FIXED_DEPOSIT && v.type() != null && v.fd() != null) {
            errors.reject("fd", "Only fixed deposit accounts have deposit terms");
        }
        errors.throwIfInvalid();
    }
}
