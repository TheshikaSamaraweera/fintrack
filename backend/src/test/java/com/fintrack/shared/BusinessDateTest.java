package com.fintrack.shared;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class BusinessDateTest {

    private static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo"); // UTC+05:30

    @Test
    void lateEveningAndAfterMidnightInColomboAreDifferentDays() {
        Instant at2330 = Instant.parse("2026-11-24T18:00:00Z"); // 23:30 Colombo
        Instant at0030 = Instant.parse("2026-11-24T19:00:00Z"); // 00:30 next day Colombo
        assertThat(BusinessDate.of(at2330, COLOMBO).value()).isEqualTo(LocalDate.of(2026, 11, 24));
        assertThat(BusinessDate.of(at0030, COLOMBO).value()).isEqualTo(LocalDate.of(2026, 11, 25));
    }

    @Test
    void sameInstantIsDifferentDateForDifferentUsers() {
        Instant instant = Instant.parse("2026-11-25T03:00:00Z");
        assertThat(BusinessDate.of(instant, ZoneId.of("America/Los_Angeles")).value()).isEqualTo(LocalDate.of(2026, 11, 24));
        assertThat(BusinessDate.of(instant, COLOMBO).value()).isEqualTo(LocalDate.of(2026, 11, 25));
    }

    @Test
    void todayUsesInjectedClockNotServerZone() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-24T20:00:00Z"), ZoneOffset.UTC);
        assertThat(BusinessDate.today(clock, COLOMBO).value()).isEqualTo(LocalDate.of(2026, 11, 25));
    }
}
