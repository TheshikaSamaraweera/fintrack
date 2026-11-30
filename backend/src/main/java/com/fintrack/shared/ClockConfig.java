package com.fintrack.shared;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.time.Clock;

/**
 * The one source of "now". Inject {@link Clock}; never call Instant.now()/LocalDate.now() directly.
 * The {@code local} profile gets a {@link ShiftableClock} so the demo seeder can build history day by day.
 * The profile is checked at runtime because native-image AOT freezes {@code @Profile} conditions.
 */
@Configuration(proxyBeanMethods = false)
class ClockConfig {

    @Bean
    Clock clock(Environment env) {
        Clock system = Clock.systemUTC();
        return env.matchesProfiles("local") ? new ShiftableClock(system) : system;
    }
}
