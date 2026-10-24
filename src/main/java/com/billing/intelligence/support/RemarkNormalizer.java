package com.billing.intelligence.support;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Deterministic, local-only remark normalization and Chinese-friendly bigram similarity. */
public final class RemarkNormalizer {
    private static final Pattern LABELED_REFERENCE = Pattern.compile(
            "(?iu)(订单|流水|交易|单号|编号|no\\.?|id)\\s*[:：#-]?\\s*[a-z0-9-]{4,}");
    private static final Pattern LONG_NUMBER = Pattern.compile("(?<![a-z0-9])\\d{4,}(?![a-z0-9])");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private RemarkNormalizer() { }

    public static String normalize(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String value = Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).strip();
        value = LABELED_REFERENCE.matcher(value).replaceAll(" ");
        value = LONG_NUMBER.matcher(value).replaceAll(" ");
        value = SEPARATORS.matcher(value).replaceAll(" ");
        return SPACES.matcher(value).replaceAll(" ").strip();
    }

    /** Similarity percentage in the inclusive range 0..100. */
    public static int similarityPercent(String normalizedLeft, String normalizedRight) {
        String left = normalize(normalizedLeft);
        String right = normalize(normalizedRight);
        if (left.isEmpty() || right.isEmpty()) {
            return 0;
        }
        if (left.equals(right)) {
            return 100;
        }
        String compactLeft = left.replace(" ", "");
        String compactRight = right.replace(" ", "");
        Set<String> leftBigrams = bigrams(compactLeft);
        Set<String> rightBigrams = bigrams(compactRight);
        if (leftBigrams.isEmpty() || rightBigrams.isEmpty()) {
            return 0;
        }
        Set<String> intersection = new HashSet<>(leftBigrams);
        intersection.retainAll(rightBigrams);
        Set<String> union = new HashSet<>(leftBigrams);
        union.addAll(rightBigrams);
        return (int) Math.round((double) intersection.size() * 100.0 / union.size());
    }

    private static Set<String> bigrams(String value) {
        Set<String> result = new HashSet<>();
        if (value.length() == 1) {
            result.add(value);
            return result;
        }
        for (int i = 0; i + 1 < value.length(); i++) {
            result.add(value.substring(i, i + 2));
        }
        return result;
    }
}
