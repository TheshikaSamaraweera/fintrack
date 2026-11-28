package com.fintrack.shared.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.Instant;

/** Cheap wake-up/smoke endpoint. Must never touch the database (CLAUDE.md rule 11). */
@RestController
class PingController {

    private final Clock clock;

    PingController(Clock clock) {
        this.clock = clock;
    }

    @GetMapping("/api/v1/ping")
    PingResponse ping() {
        return new PingResponse("ok", clock.instant());
    }

    record PingResponse(String status, Instant time) {
    }
}
