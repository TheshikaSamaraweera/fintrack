package com.fintrack.budgeting.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app.jobs")
record JobsProperties(String token, Duration lazyCatchUpInterval) {

    JobsProperties {
        lazyCatchUpInterval = lazyCatchUpInterval != null ? lazyCatchUpInterval : Duration.ofMinutes(5);
    }
}
