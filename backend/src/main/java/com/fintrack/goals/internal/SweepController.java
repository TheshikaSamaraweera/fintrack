package com.fintrack.goals.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.shared.Validation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/sweep-suggestions")
class SweepController {

    private final SweepSuggestions suggestions;

    SweepController(SweepSuggestions suggestions) {
        this.suggestions = suggestions;
    }

    /** @param goalId optional: move to this goal instead of the suggested one */
    record AcceptRequest(String goalId) {
    }

    @GetMapping
    List<SweepSuggestions.SuggestionView> pending() {
        return suggestions.pending(CurrentUser.require());
    }

    @PostMapping("/{id}/accept")
    SweepSuggestions.SuggestionView accept(@PathVariable UUID id, @RequestBody(required = false) AcceptRequest r) {
        Validation v = new Validation();
        UUID goalId = r == null ? null : v.uuid("goalId", r.goalId(), false);
        v.throwIfInvalid();
        return suggestions.accept(CurrentUser.require(), id, goalId);
    }

    @PostMapping("/{id}/dismiss")
    SweepSuggestions.SuggestionView dismiss(@PathVariable UUID id) {
        return suggestions.dismiss(CurrentUser.require(), id);
    }
}
