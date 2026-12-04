package com.fintrack.transactions.internal;

import com.fintrack.identity.CurrentUser;
import com.fintrack.profile.ProfileApi;
import com.fintrack.profile.UserOnboarded;
import com.fintrack.shared.ApiException;
import com.fintrack.shared.Validation;
import com.fintrack.transactions.CategoryClassifier;
import com.fintrack.transactions.internal.CategoryStore.Category;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@RestController
class CategoryController {

    private static final Pattern ICON = Pattern.compile("^[a-z0-9-]{1,30}$");
    private static final int USAGE_WINDOW_DAYS = 90;

    private final CategoryStore store;
    private final CategoryStatsStore stats;
    private final ProfileApi profiles;
    private final Clock clock;

    CategoryController(CategoryStore store, CategoryStatsStore stats, ProfileApi profiles, Clock clock) {
        this.store = store;
        this.stats = stats;
        this.profiles = profiles;
        this.clock = clock;
    }

    record CategoryRequest(String name, String icon, Integer sortOrder) {
    }

    /** {@code recentUses}: non-deleted expenses in the last 90 days; the quick-add sheet sorts by it. */
    record CategoryResponse(UUID id, String name, String icon, int sortOrder, boolean archived, int recentUses,
                            LocalDate lastUsed) {
        static CategoryResponse of(CategoryStore.CategoryUsage u) {
            Category c = u.category();
            return new CategoryResponse(c.id(), c.name(), c.icon(), c.sortOrder(), c.archived(), u.recentUses(),
                    u.lastUsed());
        }
    }

    /** Seeds the default categories the first time a user onboards (idempotent: only if they have none). */
    @EventListener
    @Transactional
    void onOnboarded(UserOnboarded event) {
        if (store.hasAny(event.userId())) {
            return;
        }
        int order = 0;
        for (String[] d : CategoryStore.DEFAULTS) {
            store.insert(new Category(UUID.randomUUID(), event.userId(), d[0], d[1], order++, false), clock.instant());
        }
    }

    @GetMapping("/api/v1/categories")
    @Transactional(readOnly = true)
    List<CategoryResponse> list(@RequestParam(defaultValue = "false") boolean includeArchived) {
        UUID userId = CurrentUser.require();
        LocalDate since = profiles.today(userId).minusDays(USAGE_WINDOW_DAYS);
        return store.list(userId, includeArchived, since).stream().map(CategoryResponse::of).toList();
    }

    /**
     * Category suggestion for a note in quick-add (SPEC §11 Phase 4): the user's own word statistics (nightly
     * model), then keyword rules for the default categories, then the most used category of the last 90 days.
     * {@code categoryId} is null (source NONE) only when the user has no active category.
     */
    @GetMapping("/api/v1/categories/suggest")
    @Transactional(readOnly = true)
    CategoryClassifier.Suggestion suggest(@RequestParam(required = false) String note) {
        UUID userId = CurrentUser.require();
        Validation v = new Validation();
        String text = v.optionalText("note", note, 200);
        v.throwIfInvalid();
        List<CategoryStore.CategoryUsage> active = store.list(userId, false,
                profiles.today(userId).minusDays(USAGE_WINDOW_DAYS));
        if (active.isEmpty()) {
            return new CategoryClassifier.Suggestion(null, CategoryClassifier.Source.NONE, null);
        }
        List<String> tokens = CategoryClassifier.tokens(text);
        Set<UUID> ids = active.stream().map(u -> u.category().id()).collect(Collectors.toSet());
        Optional<CategoryClassifier.Suggestion> model = tokens.isEmpty() ? Optional.empty()
                : CategoryClassifier.model(tokens, stats.stats(userId, tokens), ids);
        if (model.isPresent()) {
            return model.get();
        }
        Map<String, UUID> byName = new HashMap<>();
        active.forEach(u -> byName.putIfAbsent(u.category().name().toLowerCase(Locale.ROOT), u.category().id()));
        Optional<UUID> keyword = CategoryClassifier.keyword(tokens, byName);
        if (keyword.isPresent()) {
            return new CategoryClassifier.Suggestion(keyword.get(), CategoryClassifier.Source.KEYWORD, null);
        }
        CategoryStore.CategoryUsage mostUsed = active.stream()
                .max(Comparator.comparingInt(CategoryStore.CategoryUsage::recentUses)
                        .thenComparing(u -> -u.category().sortOrder()))
                .orElseThrow();
        return new CategoryClassifier.Suggestion(mostUsed.category().id(), CategoryClassifier.Source.MOST_USED, null);
    }

    @PostMapping("/api/v1/categories")
    @Transactional
    ResponseEntity<CategoryResponse> create(@RequestBody CategoryRequest request) {
        UUID userId = CurrentUser.require();
        profiles.requireTimeZone(userId);
        Category c = parse(userId, UUID.randomUUID(), request, null);
        store.insert(c, clock.instant());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(CategoryResponse.of(new CategoryStore.CategoryUsage(c, 0, null)));
    }

    @PutMapping("/api/v1/categories/{id}")
    @Transactional
    CategoryResponse update(@PathVariable UUID id, @RequestBody CategoryRequest request) {
        UUID userId = CurrentUser.require();
        Category current = store.find(userId, id).filter(c -> !c.archived())
                .orElseThrow(() -> ApiException.notFound("Category not found"));
        Category updated = parse(userId, id, request, current);
        store.update(updated);
        return CategoryResponse.of(new CategoryStore.CategoryUsage(updated, 0, null));
    }

    /** Used categories are archived (kept for history); unused ones are deleted (SPEC §4.17). */
    @DeleteMapping("/api/v1/categories/{id}")
    @Transactional
    ResponseEntity<Void> delete(@PathVariable UUID id) {
        UUID userId = CurrentUser.require();
        Category c = store.find(userId, id).orElseThrow(() -> ApiException.notFound("Category not found"));
        if (store.used(userId, id)) {
            store.update(new Category(c.id(), userId, c.name(), c.icon(), c.sortOrder(), true));
        } else {
            store.delete(userId, id);
        }
        return ResponseEntity.noContent().build();
    }

    private Category parse(UUID userId, UUID id, CategoryRequest r, Category current) {
        Validation v = new Validation();
        String name = v.requiredText("name", r.name(), 30);
        String icon = v.requiredText("icon", r.icon(), 30);
        if (icon != null && !ICON.matcher(icon).matches()) {
            v.reject("icon", "Unknown icon");
        }
        if (name != null && store.nameTaken(userId, name, id)) {
            v.reject("name", "You already have a category with this name");
        }
        v.throwIfInvalid();
        int sortOrder = r.sortOrder() != null ? r.sortOrder()
                : current != null ? current.sortOrder() : store.nextSortOrder(userId);
        return new Category(id, userId, name, icon, sortOrder, false);
    }
}
