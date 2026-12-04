package com.fintrack.transactions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Suggests a category for an expense note (SPEC §11 Phase 4). Inference only, plain Java (native-image safe):
 * Naive Bayes over the word counts the nightly ml-batch job learns from the user's own notes, then keyword
 * rules for the default categories; the caller falls back to the most-used category.
 *
 * <p>{@link #tokens} and the scoring formula must stay identical to ml-batch's {@code Tokenizer} and
 * {@code NaiveBayes}.
 */
public final class CategoryClassifier {

    public enum Source { MODEL, KEYWORD, MOST_USED, NONE }

    /** @param confidence the model's probability for its pick (0–1, 2 decimals); null for other sources */
    public record Suggestion(UUID categoryId, Source source, BigDecimal confidence) {
    }

    /**
     * The user's statistics, with word counts only for the words of the note being scored.
     *
     * @param priors     notes per category
     * @param totals     sum of word counts per category
     * @param vocabulary distinct words the user has
     * @param counts     word → category → notes containing it
     */
    public record Stats(Map<UUID, Integer> priors, Map<UUID, Integer> totals, int vocabulary,
                        Map<String, Map<UUID, Integer>> counts) {
    }

    static final int MAX_TOKEN_LENGTH = 40;
    private static final Pattern SPLIT = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern NUMBER = Pattern.compile("\\p{N}+");

    /** Lower-case word → default category name (SPEC §4.18), checked in note order. */
    private static final Map<String, String> KEYWORDS = keywords();

    private CategoryClassifier() {
    }

    public static List<String> tokens(String note) {
        if (note == null || note.isBlank()) {
            return List.of();
        }
        String text = Normalizer.normalize(note, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (String word : SPLIT.split(text)) {
            if (word.codePointCount(0, word.length()) < 2 || NUMBER.matcher(word).matches()) {
                continue;
            }
            out.add(word.length() > MAX_TOKEN_LENGTH ? word.substring(0, MAX_TOKEN_LENGTH) : word);
        }
        return new ArrayList<>(out);
    }

    /**
     * Naive Bayes with add-one smoothing over the note's known words, among {@code active} categories only.
     * Empty when no word of the note is known or no active category has notes.
     */
    public static Optional<Suggestion> model(List<String> tokens, Stats stats, Set<UUID> active) {
        List<String> known = tokens.stream().filter(stats.counts()::containsKey).toList();
        if (known.isEmpty()) {
            return Optional.empty();
        }
        int documents = stats.priors().values().stream().mapToInt(Integer::intValue).sum();
        int k = stats.priors().size();
        UUID best = null;
        double bestLog = Double.NEGATIVE_INFINITY;
        List<Double> logs = new ArrayList<>();
        for (Map.Entry<UUID, Integer> c : stats.priors().entrySet()) {
            if (!active.contains(c.getKey())) {
                continue;
            }
            double log = Math.log((c.getValue() + 1.0) / (documents + k));
            int total = stats.totals().getOrDefault(c.getKey(), 0);
            for (String t : known) {
                log += Math.log((stats.counts().get(t).getOrDefault(c.getKey(), 0) + 1.0)
                        / (total + stats.vocabulary()));
            }
            logs.add(log);
            if (log > bestLog || (log == bestLog && best != null && c.getKey().compareTo(best) < 0)) {
                bestLog = log;
                best = c.getKey();
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        double sum = 0;
        for (double l : logs) {
            sum += Math.exp(l - bestLog);
        }
        BigDecimal confidence = BigDecimal.valueOf(1 / sum).setScale(2, RoundingMode.HALF_EVEN);
        return Optional.of(new Suggestion(best, Source.MODEL, confidence));
    }

    /** @param activeByName the user's active categories by lower-case name */
    public static Optional<UUID> keyword(List<String> tokens, Map<String, UUID> activeByName) {
        for (String t : tokens) {
            String name = KEYWORDS.get(t);
            if (name != null && activeByName.containsKey(name)) {
                return Optional.of(activeByName.get(name));
            }
        }
        return Optional.empty();
    }

    private static Map<String, String> keywords() {
        Map<String, String> m = new java.util.HashMap<>();
        put(m, "food", "lunch", "dinner", "breakfast", "rice", "kottu", "coffee", "tea", "hoppers", "cafe",
                "restaurant", "food", "pizza", "burger", "snack", "snacks", "bakery", "biriyani");
        put(m, "groceries", "keells", "cargills", "arpico", "glomark", "laugfs", "supermarket", "grocery",
                "groceries", "vegetables", "veg", "fruit", "fruits", "milk", "bread", "fish", "chicken");
        put(m, "transport", "bus", "train", "pickme", "uber", "taxi", "tuk", "tuktuk", "fare", "parking",
                "highway", "ride", "cab");
        put(m, "fuel", "petrol", "diesel", "fuel", "ioc", "ceypetco", "octane");
        put(m, "bills & utilities", "electricity", "ceb", "leco", "water", "internet", "wifi", "dialog", "mobitel",
                "slt", "hutch", "airtel", "reload", "bill", "phone");
        put(m, "rent", "rent", "lease", "boarding");
        put(m, "shopping", "clothes", "shoes", "daraz", "shirt", "dress", "odel", "amazon");
        put(m, "health", "pharmacy", "medicine", "medicines", "doctor", "hospital", "channelling", "dental",
                "clinic", "osusala");
        put(m, "entertainment", "movie", "cinema", "netflix", "spotify", "youtube", "concert", "game", "games");
        put(m, "education", "tuition", "class", "books", "book", "course", "school", "fees", "exam");
        put(m, "personal care", "salon", "haircut", "barber", "cosmetics", "shampoo", "soap");
        put(m, "gifts", "gift", "gifts", "present", "birthday", "wedding");
        put(m, "travel", "hotel", "trip", "flight", "airbnb", "tour", "booking");
        return Map.copyOf(m);
    }

    private static void put(Map<String, String> m, String category, String... words) {
        for (String w : words) {
            m.putIfAbsent(w, category);
        }
    }
}
