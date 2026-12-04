package com.fintrack.mlbatch;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenizerTest {

    @Test
    void lowercasesSplitsAndDeduplicates() {
        assertThat(Tokenizer.tokens("Lunch at KFC, lunch again!")).containsExactly("lunch", "at", "kfc", "again");
    }

    @Test
    void keepsSinhalaAndTamilWords() {
        assertThat(Tokenizer.tokens("බත් පැකට් 2")).containsExactly("බත්", "පැකට්");
        assertThat(Tokenizer.tokens("சாப்பாடு bus")).containsExactly("சாப்பாடு", "bus");
    }

    @Test
    void dropsNumbersSingleLettersAndBlankNotes() {
        assertThat(Tokenizer.tokens("x 1500 rs. 2kg rice")).containsExactly("rs", "2kg", "rice");
        assertThat(Tokenizer.tokens(null)).isEmpty();
        assertThat(Tokenizer.tokens("   ")).isEmpty();
    }

    @Test
    void normalizesCompatibilityFormsAndCapsLength() {
        assertThat(Tokenizer.tokens("ＰｉｃｋＭｅ")).containsExactly("pickme");
        assertThat(Tokenizer.tokens("a".repeat(60)).get(0)).hasSize(Tokenizer.MAX_LENGTH);
    }
}
