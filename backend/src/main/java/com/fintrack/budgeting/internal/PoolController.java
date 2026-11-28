package com.fintrack.budgeting.internal;

import com.fintrack.budgeting.PeriodApi;
import com.fintrack.budgeting.PeriodView;
import com.fintrack.identity.CurrentUser;
import com.fintrack.ledger.JournalType;
import com.fintrack.ledger.LedgerAccountRef;
import com.fintrack.ledger.LedgerService;
import com.fintrack.shared.Money;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
class PoolController {

    private final LedgerService ledger;
    private final PeriodApi periods;
    private final MoneyMovements movements;

    PoolController(LedgerService ledger, PeriodApi periods, MoneyMovements movements) {
        this.ledger = ledger;
        this.periods = periods;
        this.movements = movements;
    }

    /** {@code balance} is the unallocated money in the main pool. */
    record PoolResponse(Money balance, Money incomeThisPeriod, Money allocatedThisPeriod, String yearMonth) {
    }

    record AllocationRequest(String toType, String toId, String amount) {
    }

    record TransferRequest(String from, String to, String amount, String note) {
    }

    @GetMapping("/api/v1/pool")
    PoolResponse pool() {
        UUID userId = CurrentUser.require();
        PeriodView period = periods.currentMonth(userId);
        LedgerAccountRef pool = LedgerAccountRef.mainPool();
        Map<JournalType, Money> flows = ledger.netFlows(userId, pool, period.start(), period.end());
        return new PoolResponse(ledger.balance(userId, pool),
                flows.getOrDefault(JournalType.INCOME, Money.ZERO),
                flows.getOrDefault(JournalType.ALLOCATION, Money.ZERO).negate(),
                period.yearMonth().toString());
    }

    @PostMapping("/api/v1/allocations")
    ResponseEntity<MoneyMovements.MovementResponse> allocate(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody AllocationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(movements.allocate(CurrentUser.require(),
                request.toType(), request.toId(), request.amount(), idempotencyKey));
    }

    @PostMapping("/api/v1/transfers")
    ResponseEntity<MoneyMovements.MovementResponse> transfer(
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody TransferRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(movements.transfer(CurrentUser.require(),
                request.from(), request.to(), request.amount(), request.note(), idempotencyKey));
    }
}
