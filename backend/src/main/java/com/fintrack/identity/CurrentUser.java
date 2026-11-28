package com.fintrack.identity;

import com.fintrack.shared.ApiException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;
import java.util.UUID;

/**
 * The authenticated user's ID, taken from the access token subject.
 * Every data query must be scoped by this ID; never accept a userId from a request body.
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Optional<UUID> find() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwt) {
            try {
                return Optional.of(UUID.fromString(jwt.getName()));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public static UUID require() {
        return find().orElseThrow(() -> ApiException.unauthorized("Authentication required"));
    }
}
