package com.fintrack.shared;

import java.util.LinkedHashMap;
import java.util.Map;

/** Collects field errors in services and throws one VALIDATION_FAILED with all of them. */
public final class Validation {

    private final Map<String, String> errors = new LinkedHashMap<>();

    public Map<String, String> errors() {
        return errors;
    }

    public Validation reject(String field, String message) {
        errors.putIfAbsent(field, message);
        return this;
    }

    public boolean has(String field) {
        return errors.containsKey(field);
    }

    /** Trims; records an error if blank or longer than {@code max}. */
    public String requiredText(String field, String raw, int max) {
        String value = raw == null ? "" : raw.strip();
        if (value.isEmpty()) {
            reject(field, "Required");
            return null;
        }
        if (value.length() > max) {
            reject(field, "At most " + max + " characters");
            return null;
        }
        return value;
    }

    /** Trims; blank becomes null; records an error if longer than {@code max}. */
    public String optionalText(String field, String raw, int max) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.strip();
        if (value.length() > max) {
            reject(field, "At most " + max + " characters");
            return null;
        }
        return value;
    }

    public <T> T required(String field, T value) {
        if (value == null) {
            reject(field, "Required");
        }
        return value;
    }

    /** Parses an enum constant by name; null/blank gives {@code fallback} (which may be null). */
    public <E extends Enum<E>> E enumValue(String field, Class<E> type, String raw, E fallback) {
        if (raw == null || raw.isBlank()) {
            if (fallback == null) {
                reject(field, "Required");
            }
            return fallback;
        }
        try {
            return Enum.valueOf(type, raw.strip().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            reject(field, "Must be one of " + java.util.Arrays.toString(type.getEnumConstants()));
            return null;
        }
    }

    public java.util.UUID uuid(String field, String raw, boolean required) {
        if (raw == null || raw.isBlank()) {
            if (required) {
                reject(field, "Required");
            }
            return null;
        }
        try {
            return java.util.UUID.fromString(raw.strip());
        } catch (IllegalArgumentException e) {
            reject(field, "Not a valid id");
            return null;
        }
    }

    public void throwIfInvalid() {
        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors);
        }
    }
}
