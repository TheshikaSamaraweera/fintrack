package com.fintrack.accounts;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What other modules may ask the accounts module. Every call is scoped by the owning user. */
public interface AccountsApi {

    Optional<AccountInfo> find(UUID userId, UUID accountId);

    /** @throws com.fintrack.shared.ApiException 404 if the account doesn't exist, isn't the user's, or is archived */
    AccountInfo requireActive(UUID userId, UUID accountId);

    List<AccountInfo> list(UUID userId, boolean includeArchived);

    DailyLimits dailyLimits(UUID userId, UUID accountId);

    /** Terms of a FIXED_DEPOSIT account, if it is one. */
    Optional<FixedDeposit> fixedDeposit(UUID userId, UUID accountId);

    /** Terms of every active FIXED_DEPOSIT account, by account id. */
    java.util.Map<UUID, FixedDeposit> fixedDeposits(UUID userId);
}
