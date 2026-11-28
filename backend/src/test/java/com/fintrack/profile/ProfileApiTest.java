package com.fintrack.profile;

import com.fintrack.support.Api;
import com.fintrack.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProfileApiTest extends IntegrationTest {

    @Test
    void newUserIsNotOnboarded() throws Exception {
        Api.Login user = Api.register(mvc);
        mvc.perform(get("/api/v1/profile").header("Authorization", user.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarded").value(false));
    }

    @Test
    void onboardingStoresNormalizedProfileAndIsRepeatable() throws Exception {
        Api.Login user = Api.register(mvc);
        String body = "{\"displayName\":\"  Navod \",\"currency\":\"lkr\",\"timeZone\":\"Asia/Colombo\"}";
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", user.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarded").value(true))
                .andExpect(jsonPath("$.displayName").value("Navod"))
                .andExpect(jsonPath("$.currency").value("LKR"))
                .andExpect(jsonPath("$.weekStart").value("MONDAY"))
                .andExpect(jsonPath("$.locale").value("en"));
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", user.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("Navod", "USD", "UTC")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("USD"));
    }

    @Test
    void rejectsInvalidCurrencyZoneAndName() throws Exception {
        Api.Login user = Api.register(mvc);
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", user.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("", "XYZ", "+05:30")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.displayName").exists())
                .andExpect(jsonPath("$.errors.currency").exists())
                .andExpect(jsonPath("$.errors.timeZone").exists());
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"A\",\"currency\":\"LKR\",\"timeZone\":\"UTC\",\"weekStart\":\"FUNDAY\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void updateRequiresOnboardingThenUpdates() throws Exception {
        Api.Login user = Api.register(mvc);
        mvc.perform(put("/api/v1/profile").header("Authorization", user.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("A", "LKR", "Asia/Colombo")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", user.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("A", "LKR", "Asia/Colombo")));
        mvc.perform(put("/api/v1/profile").header("Authorization", user.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("B", "LKR", "Europe/London")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayName").value("B"))
                .andExpect(jsonPath("$.timeZone").value("Europe/London"));
    }

    @Test
    void usersCannotSeeEachOthersProfile() throws Exception {
        Api.Login alice = Api.register(mvc);
        Api.Login bob = Api.register(mvc);
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", alice.bearer())
                .contentType(MediaType.APPLICATION_JSON).content(Api.profileJson("Alice", "LKR", "Asia/Colombo")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/profile").header("Authorization", bob.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.onboarded").value(false));
        // A userId smuggled into the body is ignored; Bob's onboarding only touches Bob.
        mvc.perform(post("/api/v1/profile/onboarding").header("Authorization", bob.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"00000000-0000-0000-0000-000000000000\",\"displayName\":\"Bob\",\"currency\":\"USD\",\"timeZone\":\"UTC\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/profile").header("Authorization", alice.bearer()))
                .andExpect(jsonPath("$.displayName").value("Alice"))
                .andExpect(jsonPath("$.currency").value("LKR"));
    }
}
