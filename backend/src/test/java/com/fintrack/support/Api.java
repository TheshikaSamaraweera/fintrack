package com.fintrack.support;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Small helpers for driving the API in tests. */
public final class Api {

    private Api() {
    }

    public record Login(String email, String accessToken, Cookie refreshCookie) {
        public String bearer() {
            return "Bearer " + accessToken;
        }
    }

    public static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    public static String credentials(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    public static Login register(MockMvc mvc) throws Exception {
        String email = uniqueEmail();
        MvcResult result = mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(credentials(email, "correct-horse-battery")))
                .andReturn();
        if (result.getResponse().getStatus() != 201) {
            throw new AssertionError("register failed: " + result.getResponse().getContentAsString());
        }
        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        return new Login(email, token, result.getResponse().getCookie("fintrack_rt"));
    }

    public static String profileJson(String name, String currency, String zone) {
        return "{\"displayName\":\"" + name + "\",\"currency\":\"" + currency + "\",\"timeZone\":\"" + zone
                + "\",\"weekStart\":\"MONDAY\",\"locale\":\"en-LK\"}";
    }
}
