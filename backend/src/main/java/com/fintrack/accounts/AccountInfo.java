package com.fintrack.accounts;

import java.time.Instant;
import java.util.UUID;

public record AccountInfo(UUID id, UUID userId, String name, AccountType type, String color, String icon,
                          int sortOrder, LeftoverPolicy leftoverPolicy, UUID leftoverTargetId, boolean archived,
                          Instant createdAt) {
}
