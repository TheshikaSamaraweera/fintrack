package com.fintrack.identity.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("app.auth")
record AuthProperties(
        String jwtSecret,
        Duration accessTokenTtl,
        Duration refreshTokenTtl,
        boolean cookieSecure,
        String cookieName,
        int rateLimitPerMinute) {

    static final String ISSUER = "fintrack";
    static final String COOKIE_PATH = "/api/v1/auth";

    AuthProperties {
        if (jwtSecret == null || jwtSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.auth.jwt-secret (JWT_SECRET) must be set and at least 32 bytes long");
        }
        accessTokenTtl = accessTokenTtl != null ? accessTokenTtl : Duration.ofMinutes(15);
        refreshTokenTtl = refreshTokenTtl != null ? refreshTokenTtl : Duration.ofDays(30);
        cookieName = cookieName != null ? cookieName : "fintrack_rt";
        rateLimitPerMinute = rateLimitPerMinute > 0 ? rateLimitPerMinute : 10;
    }
}
