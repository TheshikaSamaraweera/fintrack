package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.JobRunner;
import com.fintrack.identity.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs due period closes for the calling user before the request is handled, at most once
 * per user per {@code app.jobs.lazy-catch-up-interval}. This is what keeps day results
 * correct when the free instance slept through the hourly tick.
 */
@Configuration(proxyBeanMethods = false)
class LazyCatchUpInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private static final Logger log = LoggerFactory.getLogger(LazyCatchUpInterceptor.class);
    private static final int MAX_TRACKED_USERS = 10_000;

    private final JobRunner runner;
    private final JobsProperties props;
    private final Clock clock;
    private final Map<UUID, Instant> lastRun = new ConcurrentHashMap<>();

    LazyCatchUpInterceptor(JobRunner runner, JobsProperties props, Clock clock) {
        this.runner = runner;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this)
                .addPathPatterns("/api/v1/**")
                .excludePathPatterns("/api/v1/auth/**", "/api/v1/ping");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        CurrentUser.find().ifPresent(this::catchUp);
        return true;
    }

    private void catchUp(UUID userId) {
        Instant now = clock.instant();
        Instant previous = lastRun.get(userId);
        if (previous != null && previous.plus(props.lazyCatchUpInterval()).isAfter(now)) {
            return;
        }
        if (lastRun.size() > MAX_TRACKED_USERS) {
            lastRun.clear();
        }
        try {
            JobRunner.Result result = runner.runDueFor(userId, now);
            if (result.outcome() == JobRunner.Outcome.RAN) {
                lastRun.put(userId, now);
            }
        } catch (RuntimeException e) {
            // Never fail the user's request because background catch-up failed; the tick will retry.
            log.warn("Lazy catch-up failed", e);
        }
    }
}
