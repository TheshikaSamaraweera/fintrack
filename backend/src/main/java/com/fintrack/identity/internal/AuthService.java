package com.fintrack.identity.internal;

import com.fintrack.shared.ApiException;
import com.fintrack.shared.ErrorCode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
class AuthService {

    /** Two tabs refreshing with the same token at once is not theft; don't log the user out for it. */
    private static final Duration REUSE_GRACE = Duration.ofSeconds(30);

    private final AppUserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final AuthProperties props;
    private final Clock clock;
    private final String dummyHash;

    AuthService(AppUserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                TokenService tokenService, AuthProperties props, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.props = props;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("timing-equalizer-not-a-password");
    }

    record Session(UUID userId, String email, String accessToken, String refreshToken) {
    }

    @Transactional
    public Session register(String email, String password) {
        String normalized = normalize(email);
        if (users.existsByEmail(normalized)) {
            throw ApiException.conflict(ErrorCode.EMAIL_TAKEN, "An account with this email already exists");
        }
        AppUser user = new AppUser(normalized, passwordEncoder.encode(password), clock.instant());
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict(ErrorCode.EMAIL_TAKEN, "An account with this email already exists");
        }
        return issue(user);
    }

    @Transactional
    public Session login(String email, String password) {
        Optional<AppUser> user = users.findByEmail(normalize(email));
        // Always run one BCrypt check so response time doesn't reveal whether the email exists.
        String hash = user.map(AppUser::passwordHash).orElse(dummyHash);
        boolean matches = passwordEncoder.matches(password, hash);
        if (user.isEmpty() || !matches) {
            throw ApiException.unauthorized("Invalid email or password");
        }
        return issue(user.get());
    }

    @Transactional(noRollbackFor = ApiException.class)
    public Session refresh(String rawRefreshToken) {
        Instant now = clock.instant();
        RefreshToken token = refreshTokens.findForUpdate(TokenService.hash(rawRefreshToken))
                .orElseThrow(() -> ApiException.unauthorized("Invalid refresh token"));
        if (token.isRevoked()) {
            if (token.revokedAt().plus(REUSE_GRACE).isBefore(now)) {
                // A rotated token came back long after rotation: treat as stolen, end every session.
                refreshTokens.revokeAllForUser(token.userId(), now);
            }
            throw ApiException.unauthorized("Refresh token is no longer valid");
        }
        if (token.isExpired(now)) {
            throw ApiException.unauthorized("Refresh token expired");
        }
        token.revoke(now);
        AppUser user = users.findById(token.userId())
                .orElseThrow(() -> ApiException.unauthorized("Invalid refresh token"));
        return issue(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        refreshTokens.findForUpdate(TokenService.hash(rawRefreshToken))
                .ifPresent(t -> t.revoke(clock.instant()));
    }

    private Session issue(AppUser user) {
        Instant now = clock.instant();
        refreshTokens.deleteExpiredForUser(user.getId(), now);
        String raw = tokenService.newRefreshToken();
        refreshTokens.save(new RefreshToken(user.getId(), TokenService.hash(raw), now, now.plus(props.refreshTokenTtl())));
        return new Session(user.getId(), user.email(), tokenService.accessToken(user.getId()), raw);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
