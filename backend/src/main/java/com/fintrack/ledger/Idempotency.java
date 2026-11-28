package com.fintrack.ledger;

import com.fintrack.shared.ValidationFailedException;

import java.util.Map;
import java.util.Objects;

/** An {@code Idempotency-Key} header plus a fingerprint of the request body it was sent with. */
public record Idempotency(String key, String fingerprint) {

    public static final int MAX_KEY_LENGTH = 100;

    public Idempotency {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fingerprint, "fingerprint");
    }

    /** @return null when no key was sent. */
    public static Idempotency fromHeader(String header, String fingerprint) {
        if (header == null || header.isBlank()) {
            return null;
        }
        String key = header.strip();
        if (key.length() > MAX_KEY_LENGTH) {
            throw new ValidationFailedException(Map.of("Idempotency-Key", "At most " + MAX_KEY_LENGTH + " characters"));
        }
        return new Idempotency(key, fingerprint);
    }
}
