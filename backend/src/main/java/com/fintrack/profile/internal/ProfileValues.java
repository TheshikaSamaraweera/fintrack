package com.fintrack.profile.internal;

import com.fintrack.profile.AnomalySensitivity;
import com.fintrack.shared.ValidationFailedException;

import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.Currency;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Validated, normalized profile fields. Construction fails with VALIDATION_FAILED on bad input. */
/** @param anomalySensitivity null = keep the current value (NORMAL for a new profile) */
record ProfileValues(String displayName, String currency, String timeZone, DayOfWeek weekStart, String locale,
                     AnomalySensitivity anomalySensitivity) {

    private static final Set<String> ZONES = ZoneId.getAvailableZoneIds();

    static ProfileValues parse(ProfileController.ProfileRequest r) {
        Map<String, String> errors = new LinkedHashMap<>();

        String name = r.displayName() == null ? "" : r.displayName().strip();
        if (name.isEmpty() || name.length() > 60) {
            errors.put("displayName", "must be 1-60 characters");
        }

        String currency = r.currency() == null ? "" : r.currency().strip().toUpperCase(Locale.ROOT);
        if (!isIsoCurrency(currency)) {
            errors.put("currency", "must be an ISO 4217 currency code, e.g. LKR");
        }

        String zone = r.timeZone() == null ? "" : r.timeZone().strip();
        // Region IDs only ("Asia/Colombo", "UTC"); reject fixed offsets like "+05:30" which ignore DST rules.
        if (!ZONES.contains(zone)) {
            errors.put("timeZone", "must be an IANA time zone, e.g. Asia/Colombo");
        }

        DayOfWeek weekStart = r.weekStart() == null ? DayOfWeek.MONDAY : r.weekStart();

        String locale = r.locale() == null || r.locale().isBlank() ? "en" : r.locale().strip();
        if (locale.length() > 35 || Locale.forLanguageTag(locale).getLanguage().isEmpty()) {
            errors.put("locale", "must be a BCP 47 language tag, e.g. en-LK");
        }

        if (!errors.isEmpty()) {
            throw new ValidationFailedException(errors);
        }
        return new ProfileValues(name, currency, zone, weekStart, Locale.forLanguageTag(locale).toLanguageTag(),
                r.anomalySensitivity());
    }

    private static boolean isIsoCurrency(String code) {
        if (!code.matches("[A-Z]{3}")) {
            return false;
        }
        try {
            Currency.getInstance(code);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
