package com.fintrack.shared;

import org.springframework.http.HttpStatus;

import java.util.Map;

/** 400 VALIDATION_FAILED with per-field messages, for checks that run in services. */
public class ValidationFailedException extends ApiException {

    private final Map<String, String> errors;

    public ValidationFailedException(Map<String, String> errors) {
        super(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_FAILED, "Request validation failed");
        this.errors = Map.copyOf(errors);
    }

    public Map<String, String> errors() {
        return errors;
    }
}
