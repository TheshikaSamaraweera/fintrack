package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NaiveBayesTest {

    static final UUID FOOD = UUID.fromString("00000000-0000-0000-0000-00000000000f");
    static final UUID BUS = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    static NaiveBayes.Doc doc(String note, UUID category) {
        return new NaiveBayes.Doc(Tokenizer.tokens(note), category);
    }

    @Test
    void countsNotesPerWordAndCategory() {
        NaiveBayes nb = NaiveBayes.train(List.of(doc("lunch rice", FOOD), doc("lunch lunch", FOOD),
                doc("bus fare", BUS)));
        assertThat(nb.count("lunch", FOOD)).isEqualTo(2); // once per note, not per occurrence
        assertThat(nb.count("rice", FOOD)).isEqualTo(1);
        assertThat(nb.count("lunch", BUS)).isZero();
        assertThat(nb.docs(FOOD)).isEqualTo(2);
        assertThat(nb.docs(BUS)).isEqualTo(1);
        assertThat(nb.vocabulary()).isEqualTo(4);
    }

    @Test
    void predictsTheCategoryWhoseWordsMatch() {
        NaiveBayes nb = NaiveBayes.train(List.of(doc("lunch rice", FOOD), doc("kottu dinner", FOOD),
                doc("lunch", FOOD), doc("bus fare", BUS), doc("pickme ride", BUS)));
        assertThat(nb.predict(Tokenizer.tokens("Bus to work")).orElseThrow()).isEqualTo(BUS);
        assertThat(nb.predict(Tokenizer.tokens("chicken kottu")).orElseThrow()).isEqualTo(FOOD);
        // No known word: no model answer (the API falls back to keywords, then the most used category).
        assertThat(nb.predict(Tokenizer.tokens("something new"))).isEmpty();
    }

    @Test
    void holdoutAccuracyUsesTheNewestFifthOfNotes() {
        List<NaiveBayes.Doc> docs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            docs.add(doc("lunch rice", FOOD));
            docs.add(doc("bus fare", BUS));
        }
        // The newest 20% (4 of 20): two the model gets right, two it can't know.
        docs.add(doc("lunch", FOOD));
        docs.add(doc("bus", BUS));
        docs.add(doc("lunch", BUS));
        docs.add(doc("fare", FOOD));
        NaiveBayes.Holdout h = NaiveBayes.holdout(docs);
        assertThat(h.evaluated()).isEqualTo(4);
        assertThat(h.correct()).isEqualTo(2);
    }

    @Test
    void tooFewNotesAreNotEvaluated() {
        assertThat(NaiveBayes.holdout(List.of(doc("lunch", FOOD), doc("bus", BUS))).evaluated()).isZero();
    }
}
