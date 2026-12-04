package com.fintrack.transactions;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CategoryClassifierTest {

    static final UUID FOOD = UUID.fromString("00000000-0000-0000-0000-00000000000f");
    static final UUID BUS = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID OLD = UUID.fromString("00000000-0000-0000-0000-0000000000aa");

    /** 6 Food notes (lunch ×4, kottu ×3), 4 Transport notes (bus ×4, fare ×2); 4 words in all. */
    static final CategoryClassifier.Stats STATS = new CategoryClassifier.Stats(
            Map.of(FOOD, 6, BUS, 4),
            Map.of(FOOD, 7, BUS, 6),
            4,
            Map.of("lunch", Map.of(FOOD, 4), "kottu", Map.of(FOOD, 3), "bus", Map.of(BUS, 4)));

    @Test
    void tokensMatchTheBatchTokenizer() {
        assertThat(CategoryClassifier.tokens("Lunch at KFC, lunch again!")).containsExactly("lunch", "at", "kfc", "again");
        assertThat(CategoryClassifier.tokens("බත් පැකට් 2")).containsExactly("බත්", "පැකට්");
        assertThat(CategoryClassifier.tokens("x 1500 rs. 2kg rice")).containsExactly("rs", "2kg", "rice");
        assertThat(CategoryClassifier.tokens("ＰｉｃｋＭｅ")).containsExactly("pickme");
        assertThat(CategoryClassifier.tokens(null)).isEmpty();
    }

    @Test
    void scoresTheNoteWithNaiveBayes() {
        var s = CategoryClassifier.model(CategoryClassifier.tokens("Chicken kottu"), STATS, Set.of(FOOD, BUS))
                .orElseThrow();
        assertThat(s.categoryId()).isEqualTo(FOOD);
        assertThat(s.source()).isEqualTo(CategoryClassifier.Source.MODEL);
        // P(food) ∝ 7/12 × 4/11, P(bus) ∝ 5/12 × 1/10 → 0.84
        assertThat(s.confidence()).isEqualByComparingTo("0.84");

        assertThat(CategoryClassifier.model(CategoryClassifier.tokens("bus to work"), STATS, Set.of(FOOD, BUS))
                .orElseThrow().categoryId()).isEqualTo(BUS);
    }

    @Test
    void noKnownWordOrOnlyArchivedCategoriesGiveNoModelAnswer() {
        assertThat(CategoryClassifier.model(CategoryClassifier.tokens("something new"), STATS, Set.of(FOOD, BUS)))
                .isEmpty();
        assertThat(CategoryClassifier.model(CategoryClassifier.tokens("kottu"), STATS, Set.of(OLD))).isEmpty();
        // Food archived: the best active category is still offered.
        assertThat(CategoryClassifier.model(CategoryClassifier.tokens("kottu"), STATS, Set.of(BUS))
                .orElseThrow().categoryId()).isEqualTo(BUS);
    }

    @Test
    void keywordRulesUseTheDefaultCategoryNames() {
        Map<String, UUID> byName = Map.of("food", FOOD, "transport", BUS);
        assertThat(CategoryClassifier.keyword(CategoryClassifier.tokens("PickMe to office"), byName)).contains(BUS);
        assertThat(CategoryClassifier.keyword(CategoryClassifier.tokens("coffee"), byName)).contains(FOOD);
        // Groceries isn't one of this user's categories.
        assertThat(CategoryClassifier.keyword(CategoryClassifier.tokens("keells"), byName)).isEmpty();
    }
}
