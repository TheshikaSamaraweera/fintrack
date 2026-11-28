package com.fintrack.identity;

import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "app.auth.rate-limit-per-minute=3")
class AuthRateLimitTest extends IntegrationTest {

    @Test
    void loginIsRateLimitedPerClientIp() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/v1/auth/login").header("X-Forwarded-For", "203.0.113.7")
                            .contentType(MediaType.APPLICATION_JSON).content(Api.credentials(Api.uniqueEmail(), "whatever-pass")))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/v1/auth/login").header("X-Forwarded-For", "203.0.113.7")
                        .contentType(MediaType.APPLICATION_JSON).content(Api.credentials(Api.uniqueEmail(), "whatever-pass")))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        // A different client is unaffected.
        mvc.perform(post("/api/v1/auth/login").header("X-Forwarded-For", "198.51.100.9")
                        .contentType(MediaType.APPLICATION_JSON).content(Api.credentials(Api.uniqueEmail(), "whatever-pass")))
                .andExpect(status().isUnauthorized());
    }
}
