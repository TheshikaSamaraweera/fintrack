package com.fintrack.budgeting.internal;

import com.fintrack.identity.CurrentUser;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/allocation-templates")
class AllocationTemplateController {

    private final AllocationTemplates templates;

    AllocationTemplateController(AllocationTemplates templates) {
        this.templates = templates;
    }

    record LineView(String toType, UUID toId, Money amount) {
    }

    record TemplateView(UUID id, String name, Money total, List<LineView> lines) {

        static TemplateView of(AllocationTemplateStore.Template t) {
            return new TemplateView(t.id(), t.name(), t.total(),
                    t.lines().stream().map(l -> new LineView(l.toType(), l.toId(), l.amount())).toList());
        }
    }

    @GetMapping
    List<TemplateView> list() {
        return templates.list(CurrentUser.require()).stream().map(TemplateView::of).toList();
    }

    @PostMapping
    ResponseEntity<TemplateView> create(@RequestBody AllocationTemplates.TemplateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(TemplateView.of(templates.create(CurrentUser.require(), request)));
    }

    @PutMapping("/{id}")
    TemplateView update(@PathVariable UUID id, @RequestBody AllocationTemplates.TemplateRequest request) {
        return TemplateView.of(templates.update(CurrentUser.require(), id, request));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        templates.delete(CurrentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/apply")
    ResponseEntity<AllocationTemplates.ApplyResult> apply(
            @PathVariable UUID id,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) AllocationTemplates.ApplyRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(templates.apply(CurrentUser.require(), id, request, idempotencyKey));
    }
}
