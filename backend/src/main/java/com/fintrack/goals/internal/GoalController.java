package com.fintrack.goals.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerService;
import com.fintrack.shared.Money;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/goals")
class GoalController {

    private final GoalService service;

    GoalController(GoalService service) {
        this.service = service;
    }

    record GoalRequest(String name, String icon, String targetAmount, String targetDate) {
    }

    record ContributionRequest(String from, String amount) {
    }

    record WithdrawalRequest(String to, String amount) {
    }

    record PrioritiesRequest(List<String> goalIds) {
    }

    record Milestone(int percent, Instant reachedAt) {
    }

    /**
     * @param counterparty "pool", an account id, or "goal:{id}"; where the money came from (amount &gt; 0)
     *                     or went to (amount &lt; 0)
     */
    record HistoryEntry(UUID journalId, JournalType type, Money amount, LocalDate businessDate, Instant occurredAt,
                        String counterparty, String description) {
    }

    record GoalDetail(GoalService.GoalView goal, List<Milestone> milestones, List<HistoryEntry> history) {
    }

    @GetMapping
    List<GoalService.GoalView> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        return service.list(CurrentUser.require(), includeArchived);
    }

    @PostMapping
    ResponseEntity<GoalService.GoalView> create(@RequestBody GoalRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(CurrentUser.require(),
                GoalService.parse(r.name(), r.icon(), r.targetAmount(), r.targetDate())));
    }

    @GetMapping("/{id}")
    GoalDetail get(@PathVariable UUID id) {
        UUID userId = CurrentUser.require();
        GoalService.GoalView goal = service.get(userId, id);
        List<Milestone> milestones = service.milestones(userId, id).stream()
                .map(m -> new Milestone(m.percent(), m.reachedAt())).toList();
        List<HistoryEntry> history = service.history(userId, id).stream().map(GoalController::entry).toList();
        return new GoalDetail(goal, milestones, history);
    }

    @PutMapping("/{id}")
    GoalService.GoalView update(@PathVariable UUID id, @RequestBody GoalRequest r) {
        return service.update(CurrentUser.require(), id,
                GoalService.parse(r.name(), r.icon(), r.targetAmount(), r.targetDate()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        service.delete(CurrentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/priorities")
    List<GoalService.GoalView> priorities(@RequestBody PrioritiesRequest r) {
        return service.reorder(CurrentUser.require(), r.goalIds());
    }

    @PostMapping("/{id}/contributions")
    ResponseEntity<GoalService.MovementResponse> contribute(
            @PathVariable UUID id, @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody ContributionRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.contribute(CurrentUser.require(), id, r.from(), r.amount(), idempotencyKey));
    }

    @PostMapping("/{id}/withdrawals")
    ResponseEntity<GoalService.MovementResponse> withdraw(
            @PathVariable UUID id, @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody WithdrawalRequest r) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.withdraw(CurrentUser.require(), id, r.to(), r.amount(), idempotencyKey));
    }

    private static HistoryEntry entry(LedgerService.Movement m) {
        return new HistoryEntry(m.journalId(), m.type(), m.amount(), m.businessDate(),
                m.occurredAt(), GoalService.label(m.counterparty()), m.description());
    }
}
