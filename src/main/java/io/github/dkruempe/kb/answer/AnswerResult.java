package io.github.dkruempe.kb.answer;

import java.util.List;

/** Verified answer or an explicit abstention with the evidence still attached. */
public record AnswerResult(boolean answerable, boolean insufficient, String answer,
        List<String> citations, AnswerVerifier.Verification verification, String provider,
        String model, long latencyMs, List<Evidence> evidence) {

    public AnswerResult {
        citations = citations == null ? List.of() : List.copyOf(citations);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
    }

    public static AnswerResult insufficient(String provider, String model, long latencyMs,
            List<Evidence> evidence, AnswerVerifier.Verification verification, String reason) {
        AnswerVerifier.Verification effective = verification == null
                ? AnswerVerifier.Verification.insufficient() : verification;
        return new AnswerResult(false, true,
                "Insufficient evidence: no verified answer was generated. " + reason,
                List.of(), effective, provider, model, latencyMs, evidence);
    }
}
