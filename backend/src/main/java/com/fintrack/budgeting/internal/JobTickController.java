package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.JobRunner;
import com.fintrack.profile.ProfileApi;
import com.fintrack.shared.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Hourly wake-up + catch-up for every user, called by an external cron (cron-job.org)
 * with the {@code X-Job-Token} secret. Notifications that are due are sent here in later phases.
 */
@RestController
class JobTickController {

    private static final Logger log = LoggerFactory.getLogger(JobTickController.class);

    private final JobRunner runner;
    private final ProfileApi profiles;
    private final JobsProperties props;
    private final Clock clock;

    JobTickController(JobRunner runner, ProfileApi profiles, JobsProperties props, Clock clock) {
        this.runner = runner;
        this.profiles = profiles;
        this.props = props;
        this.clock = clock;
    }

    record TickResponse(int users, int ran, int skipped, int failed) {
    }

    @PostMapping("/internal/jobs/tick")
    @ResponseStatus(HttpStatus.ACCEPTED)
    TickResponse tick(@RequestHeader(name = "X-Job-Token", required = false) String token) {
        if (!validToken(token)) {
            throw ApiException.unauthorized("Invalid job token");
        }
        Instant now = clock.instant();
        int ran = 0;
        int skipped = 0;
        int failed = 0;
        var userIds = profiles.onboardedUserIds();
        for (UUID userId : userIds) {
            try {
                if (runner.runDueFor(userId, now).outcome() == JobRunner.Outcome.RAN) {
                    ran++;
                } else {
                    skipped++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.error("Job tick failed for a user", e);
            }
        }
        return new TickResponse(userIds.size(), ran, skipped, failed);
    }

    private boolean validToken(String presented) {
        String expected = props.token();
        if (expected == null || expected.isBlank() || presented == null) {
            return false; // an unconfigured token disables the endpoint rather than opening it
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), presented.getBytes(StandardCharsets.UTF_8));
    }
}
