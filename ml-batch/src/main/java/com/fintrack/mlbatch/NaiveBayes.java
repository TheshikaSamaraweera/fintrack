package com.fintrack.mlbatch;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Multinomial Naive Bayes over the words of expense notes, with add-one smoothing. Each word counts once per
 * note. Only words seen in training take part, so a note with no known word gets no answer.
 *
 * <p>The API scores with the same formula from the stored counts (CategoryClassifier):
 * {@code log((docs_c + 1) / (N + K)) + Σ log((count(w, c) + 1) / (total_c + V))}.
 */
final class NaiveBayes {

    /** One labeled note. */
    record Doc(List<String> tokens, UUID category) {
    }

    /** @param evaluated notes in the holdout (the newest 20%); 0 when there were too few notes */
    record Holdout(int evaluated, int correct) {
    }

    static final int MIN_NOTES_FOR_HOLDOUT = 10;

    private final Map<String, Map<UUID, Integer>> counts = new HashMap<>();
    private final Map<UUID, Integer> docs = new HashMap<>();
    private final Map<UUID, Integer> totals = new HashMap<>();
    private int documents;

    private NaiveBayes() {
    }

    static NaiveBayes train(List<Doc> training) {
        NaiveBayes nb = new NaiveBayes();
        for (Doc d : training) {
            if (d.tokens().isEmpty()) {
                continue;
            }
            nb.documents++;
            nb.docs.merge(d.category(), 1, Integer::sum);
            for (String t : d.tokens()) {
                nb.counts.computeIfAbsent(t, k -> new HashMap<>()).merge(d.category(), 1, Integer::sum);
                nb.totals.merge(d.category(), 1, Integer::sum);
            }
        }
        return nb;
    }

    /** Trains on the oldest 80% of the notes (in the given order) and checks the newest 20%. */
    static Holdout holdout(List<Doc> chronological) {
        List<Doc> usable = chronological.stream().filter(d -> !d.tokens().isEmpty()).toList();
        if (usable.size() < MIN_NOTES_FOR_HOLDOUT) {
            return new Holdout(0, 0);
        }
        int split = (int) Math.round(usable.size() * 0.8);
        NaiveBayes nb = train(usable.subList(0, split));
        int correct = 0;
        for (Doc d : usable.subList(split, usable.size())) {
            if (nb.predict(d.tokens()).map(d.category()::equals).orElse(false)) {
                correct++;
            }
        }
        return new Holdout(usable.size() - split, correct);
    }

    Optional<UUID> predict(List<String> tokens) {
        List<String> known = tokens.stream().filter(counts::containsKey).toList();
        if (known.isEmpty()) {
            return Optional.empty();
        }
        UUID best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        int v = counts.size();
        int k = docs.size();
        for (Map.Entry<UUID, Integer> c : docs.entrySet()) {
            double score = Math.log((c.getValue() + 1.0) / (documents + k));
            int total = totals.getOrDefault(c.getKey(), 0);
            for (String t : known) {
                score += Math.log((counts.get(t).getOrDefault(c.getKey(), 0) + 1.0) / (total + v));
            }
            if (score > bestScore || (score == bestScore && best != null && c.getKey().compareTo(best) < 0)) {
                bestScore = score;
                best = c.getKey();
            }
        }
        return Optional.ofNullable(best);
    }

    int count(String token, UUID category) {
        return counts.getOrDefault(token, Map.of()).getOrDefault(category, 0);
    }

    int docs(UUID category) {
        return docs.getOrDefault(category, 0);
    }

    int vocabulary() {
        return counts.size();
    }

    Map<String, Map<UUID, Integer>> counts() {
        return counts;
    }

    Map<UUID, Integer> priors() {
        return docs;
    }
}
