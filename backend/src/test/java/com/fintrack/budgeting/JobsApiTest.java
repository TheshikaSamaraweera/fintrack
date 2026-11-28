package com.fintrack.budgeting;

import com.fintrack.budgeting.internal.JobRunLog;
import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class JobsApiTest extends IntegrationTest {

    @Autowired
    JobRunner runner;

    @Autowired
    JobRunLog jobRunLog;

    @Autowired
    TransactionTemplate tx;

    @Test
    void tickRejectsMissingOrWrongToken() throws Exception {
        mvc.perform(post("/internal/jobs/tick"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(post("/internal/jobs/tick").header("X-Job-Token", "nope"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tickWithValidTokenRunsForOnboardedUsers() throws Exception {
        Api.Login user = Api.register(mvc);
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", user.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("A", "LKR", "Asia/Colombo")));
        mvc.perform(post("/internal/jobs/tick").header("X-Job-Token", "test-job-token"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.users").isNumber())
                .andExpect(jsonPath("$.failed").value(0));
    }

    @Test
    void runnerComputesTodayInUsersTimeZone() throws Exception {
        Api.Login la = Api.register(mvc);
        Api.Login colombo = Api.register(mvc);
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", la.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("LA", "USD", "America/Los_Angeles")));
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", colombo.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("CMB", "LKR", "Asia/Colombo")));

        Instant instant = Instant.parse("2026-11-25T03:00:00Z");
        UUID laId = userId(la);
        UUID cmbId = userId(colombo);
        assertThat(runner.runDueFor(laId, instant).today().value()).isEqualTo(LocalDate.of(2026, 11, 24));
        assertThat(runner.runDueFor(cmbId, instant).today().value()).isEqualTo(LocalDate.of(2026, 11, 25));
    }

    @Test
    void runnerSkipsUsersWithoutProfile() throws Exception {
        Api.Login user = Api.register(mvc);
        assertThat(runner.runDueFor(userId(user), clock.instant()).outcome()).isEqualTo(JobRunner.Outcome.NOT_ONBOARDED);
    }

    @Test
    void jobRunClaimIsIdempotent() throws Exception {
        UUID userId = userId(Api.register(mvc));
        Boolean first = tx.execute(s -> jobRunLog.tryClaim("DAY_CLOSE", userId, "2026-11-24"));
        Boolean second = tx.execute(s -> jobRunLog.tryClaim("DAY_CLOSE", userId, "2026-11-24"));
        Boolean otherDay = tx.execute(s -> jobRunLog.tryClaim("DAY_CLOSE", userId, "2026-11-25"));
        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(otherDay).isTrue();
    }

    private UUID userId(Api.Login login) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(Api.credentials(login.email(), "correct-horse-battery"))).andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(body, "$.user.id"));
    }
}
