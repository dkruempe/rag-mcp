package io.github.dkruempe.kb.answer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deterministic citation verifier. It never trusts the generator: every
 * sentence needs a citation that resolves to one of the supplied evidence
 * passages, and every number or identifier in the sentence must occur in the
 * cited chunk text.
 */
public final class AnswerVerifier {

    private static final Pattern CITATION = Pattern.compile("\\[(\\d+):L(\\d+)-L(\\d+)\\]");
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[.!?])\\s+");
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w-])-?\\d{2,5}(?![\\w-])");
    private static final Pattern IDENTIFIER = Pattern.compile(
            "\\b[A-Z][A-Z0-9_.-]{2,}[A-Z0-9]\\b");
    private static final Pattern INSUFFICIENT = Pattern.compile(
            "(?iu)\\bINSUFFICIENT_EVIDENCE\\b");

    private AnswerVerifier() {
    }

    public record Verification(boolean passed, double citationPrecision,
            List<String> unsupportedSentences, List<String> reasons) {

        public Verification {
            unsupportedSentences = unsupportedSentences == null ? List.of()
                    : List.copyOf(unsupportedSentences);
            reasons = reasons == null ? List.of() : List.copyOf(reasons);
        }

        public static Verification insufficient() {
            return new Verification(false, 0.0, List.of(), List.of("INSUFFICIENT_EVIDENCE"));
        }
    }

    public static Verification verify(AnswerDraft draft, List<Evidence> evidence) {
        Set<String> allowed = evidence.stream()
                .map(Evidence::citation)
                .collect(Collectors.toUnmodifiableSet());
        String text = draft.text() == null ? "" : draft.text().strip();
        if (text.isEmpty() || INSUFFICIENT.matcher(text).find()) {
            return Verification.insufficient();
        }
        List<String> unsupported = new ArrayList<>();
        List<String> reasons = new ArrayList<>();
        int sentences = 0;
        int citedSentences = 0;
        for (String raw : SENTENCE_BOUNDARY.split(text)) {
            String sentence = raw.strip();
            if (sentence.isEmpty()) {
                continue;
            }
            sentences++;
            Matcher citations = CITATION.matcher(sentence);
            List<String> cited = new ArrayList<>();
            boolean badCitation = false;
            while (citations.find()) {
                String citation = citations.group();
                if (allowed.contains(citation)) {
                    cited.add(citation);
                } else {
                    badCitation = true;
                }
            }
            if (cited.isEmpty()) {
                unsupported.add(sentence);
                reasons.add(badCitation
                        ? "citation does not resolve to supplied evidence"
                        : "sentence has no citation");
                continue;
            }
            citedSentences++;
            String haystack = citedText(cited, evidence);
            for (String token : factTokens(sentence)) {
                if (!haystack.toLowerCase(Locale.ROOT).contains(token.toLowerCase(Locale.ROOT))) {
                    unsupported.add(sentence);
                    reasons.add("token not in cited evidence: " + token);
                    break;
                }
            }
        }
        double precision = sentences == 0 ? 0.0 : citedSentences / (double) sentences;
        boolean passed = sentences > 0 && unsupported.isEmpty() && precision >= 0.9;
        return new Verification(passed, precision, unsupported, reasons);
    }

    private static String citedText(List<String> citations, List<Evidence> evidence) {
        StringBuilder text = new StringBuilder();
        for (Evidence row : evidence) {
            if (citations.contains(row.citation())) {
                text.append(row.text()).append('\n');
            }
        }
        return text.toString();
    }

    private static List<String> factTokens(String sentence) {
        List<String> tokens = new ArrayList<>();
        Matcher numbers = NUMBER.matcher(CITATION.matcher(sentence).replaceAll(" "));
        while (numbers.find()) {
            tokens.add(numbers.group());
        }
        Matcher identifiers = IDENTIFIER.matcher(CITATION.matcher(sentence).replaceAll(" "));
        while (identifiers.find()) {
            String value = identifiers.group();
            // A plain upper-case word (LOCK, TABLE) is prose, not an identifier.
            if (value.chars().anyMatch(Character::isDigit)
                    || value.contains("_") || value.contains(".")) {
                tokens.add(value);
            }
        }
        return tokens;
    }
}
