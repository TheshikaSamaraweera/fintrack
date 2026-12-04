package com.fintrack.mlbatch;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Splits an expense note into words for the category model. Works for any script (Sinhala and Tamil notes
 * included): NFKC-normalized, lower-cased, split on anything that is not a letter, mark or digit. Words of one
 * character and pure numbers are dropped; each word counts once per note.
 *
 * <p>Must stay identical to the API's copy ({@code com.fintrack.transactions.CategoryClassifier#tokens}),
 * which scores notes against the statistics this job writes.
 */
final class Tokenizer {

    static final int MAX_LENGTH = 40;
    private static final Pattern SPLIT = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern NUMBER = Pattern.compile("\\p{N}+");

    private Tokenizer() {
    }

    static List<String> tokens(String note) {
        if (note == null || note.isBlank()) {
            return List.of();
        }
        String text = Normalizer.normalize(note, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        Set<String> out = new LinkedHashSet<>();
        for (String word : SPLIT.split(text)) {
            if (word.codePointCount(0, word.length()) < 2 || NUMBER.matcher(word).matches()) {
                continue;
            }
            out.add(word.length() > MAX_LENGTH ? word.substring(0, MAX_LENGTH) : word);
        }
        return new ArrayList<>(out);
    }
}
