package com.fintrack.shared;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    void normalizesToScaleTwo() {
        assertThat(Money.of("1500").toString()).isEqualTo("1500.00");
        assertThat(Money.of(new BigDecimal("0.1")).toString()).isEqualTo("0.10");
    }

    @Test
    void roundsHalfEven() {
        assertThat(Money.of("2.345").toString()).isEqualTo("2.34");
        assertThat(Money.of("2.355").toString()).isEqualTo("2.36");
        assertThat(Money.of("-2.345").toString()).isEqualTo("-2.34");
    }

    @Test
    void arithmeticIsExact() {
        Money a = Money.of("0.10");
        Money sum = Money.ZERO;
        for (int i = 0; i < 10; i++) {
            sum = sum.plus(a);
        }
        assertThat(sum).isEqualTo(Money.of("1.00"));
        assertThat(Money.of("50000").minus(Money.of("1200"))).isEqualTo(Money.of("48800.00"));
        assertThat(Money.of("1500").times(30)).isEqualTo(Money.of("45000"));
        assertThat(Money.of("100").dividedBy(3)).isEqualTo(Money.of("33.33"));
    }

    @Test
    void equalityIgnoresInputScale() {
        assertThat(Money.of("5")).isEqualTo(Money.of("5.000"));
        assertThat(Money.of("5").hashCode()).isEqualTo(Money.of("5.000").hashCode());
    }

    @Test
    void signHelpers() {
        assertThat(Money.of("-1").isNegative()).isTrue();
        assertThat(Money.of("0").isZero()).isTrue();
        assertThat(Money.of("3").negate()).isEqualTo(Money.of("-3"));
    }

    @Test
    void divisionByZeroFails() {
        assertThatThrownBy(() -> Money.of("1").dividedBy(0)).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void serializesAsJsonString() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        assertThat(mapper.writeValueAsString(Money.of("1500"))).isEqualTo("\"1500.00\"");
        assertThat(mapper.readValue("\"12.5\"", Money.class)).isEqualTo(Money.of("12.50"));
    }
}
