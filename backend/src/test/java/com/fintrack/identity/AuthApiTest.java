package com.fintrack.identity;

import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiTest extends IntegrationTest {

    @Test
    void registerReturnsAccessTokenAndHttpOnlyRefreshCookie() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials(Api.uniqueEmail(), "correct-horse-battery")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(header().string("Set-Cookie", containsString("fintrack_rt=")))
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Strict")))
                .andExpect(header().string("Set-Cookie", containsString("Path=/api/v1/auth")));
    }

    @Test
    void emailIsCaseInsensitiveAndUnique() throws Exception {
        String email = Api.uniqueEmail();
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(Api.credentials(email, "correct-horse-battery"))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials(email.toUpperCase(), "another-password")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials(email.toUpperCase(), "correct-horse-battery")))
                .andExpect(status().isOk());
    }

    @Test
    void registerValidatesInput() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials("not-an-email", "short")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveSameError() throws Exception {
        Api.Login user = Api.register(mvc);
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials(user.email(), "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials(Api.uniqueEmail(), "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid email or password"));
    }

    @Test
    void protectedEndpointsRequireValidToken() throws Exception {
        mvc.perform(get("/api/v1/profile"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/v1/profile").header("Authorization", "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void accessTokenExpiresAfter15Minutes() throws Exception {
        Api.Login user = Api.register(mvc);
        clock.advance(Duration.ofMinutes(14));
        mvc.perform(get("/api/v1/profile").header("Authorization", user.bearer())).andExpect(status().isOk());
        clock.advance(Duration.ofMinutes(2)); // 16 min, beyond the 30 s skew
        mvc.perform(get("/api/v1/profile").header("Authorization", user.bearer())).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshRotatesTokenAndStaleBearerDoesNotBlockIt() throws Exception {
        Api.Login user = Api.register(mvc);
        MvcResult refreshed = mvc.perform(post("/api/v1/auth/refresh")
                        .cookie(user.refreshCookie())
                        .header("Authorization", "Bearer expired-or-garbage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.user.email").value(user.email()))
                .andReturn();
        Cookie rotated = refreshed.getResponse().getCookie("fintrack_rt");
        assertThat(rotated).isNotNull();
        assertThat(rotated.getValue()).isNotEqualTo(user.refreshCookie().getValue());

        mvc.perform(post("/api/v1/auth/refresh").cookie(rotated)).andExpect(status().isOk());
    }

    @Test
    void reusingRotatedTokenAfterGraceRevokesAllSessions() throws Exception {
        Api.Login user = Api.register(mvc);
        Cookie rotated = mvc.perform(post("/api/v1/auth/refresh").cookie(user.refreshCookie()))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("fintrack_rt");

        clock.advance(Duration.ofMinutes(5));
        mvc.perform(post("/api/v1/auth/refresh").cookie(user.refreshCookie()))
                .andExpect(status().isUnauthorized());
        // The legitimate (newer) token is now revoked too.
        mvc.perform(post("/api/v1/auth/refresh").cookie(rotated))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void concurrentRefreshWithinGraceDoesNotLogUserOut() throws Exception {
        Api.Login user = Api.register(mvc);
        Cookie rotated = mvc.perform(post("/api/v1/auth/refresh").cookie(user.refreshCookie()))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("fintrack_rt");
        clock.advance(Duration.ofSeconds(5));
        mvc.perform(post("/api/v1/auth/refresh").cookie(user.refreshCookie()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(rotated)).andExpect(status().isOk());
    }

    @Test
    void refreshTokenExpiresAfter30Days() throws Exception {
        Api.Login user = Api.register(mvc);
        clock.advance(Duration.ofDays(31));
        mvc.perform(post("/api/v1/auth/refresh").cookie(user.refreshCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesRefreshTokenAndClearsCookie() throws Exception {
        Api.Login user = Api.register(mvc);
        mvc.perform(post("/api/v1/auth/logout").cookie(user.refreshCookie()))
                .andExpect(status().isNoContent())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        mvc.perform(post("/api/v1/auth/refresh").cookie(user.refreshCookie()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshWithoutCookieIsUnauthorized() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void responsesCarryRequestIdAndNoPasswordEcho() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(Api.credentials(Api.uniqueEmail(), "correct-horse-battery")))
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(content -> assertThat(content.getResponse().getContentAsString())
                        .doesNotContain("correct-horse-battery"));
        mvc.perform(get("/api/v1/ping")).andExpect(header().string("X-Request-Id", not("")));
    }
}
