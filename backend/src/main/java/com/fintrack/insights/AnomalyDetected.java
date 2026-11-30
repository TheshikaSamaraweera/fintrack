package com.fintrack.insights;

import java.util.UUID;

public record AnomalyDetected(UUID userId, UUID alertId, UUID accountId, String message) {
}
