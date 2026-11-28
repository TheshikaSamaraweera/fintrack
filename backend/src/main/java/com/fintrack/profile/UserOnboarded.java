package com.fintrack.profile;

import java.util.UUID;

/** Published (synchronously, inside the transaction) each time onboarding is submitted. */
public record UserOnboarded(UUID userId, boolean firstTime) {
}
