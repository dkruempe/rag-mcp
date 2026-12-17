package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;

/**
 * Evidence aggregation for a question that names more than one product.
 *
 * <p>Each sub-question gets its own scoped retrieval, its own verdict and its
 * own references. The aggregate is only {@code complete} when the primary
 * question is answerable <em>and</em> every sub-question is answerable; partial
 * evidence is reported as partial, never as a full answer. {@code covered}
 * counts answerable sub-questions, while {@code withHits} separately records
 * sub-questions that merely returned references. This is the single place that
 * decides coverage state, so the MCP response, follow-up suggestions and any
 * later synthesis agree.</p>
 */
public final class MultiProductEvidence {

    public static final String STATUS_COMPLETE = "complete";
    public static final String STATUS_PARTIAL = "partial_evidence";
    public static final String STATUS_INSUFFICIENT = "insufficient_evidence";

    /** @param coverage {@code 1.0} answerable, {@code 0.5} hits without verdict, else 0 */
    public record SubEvidence(String product, String query, boolean answerable, String status,
            String reason, List<Reference> references, double coverage, List<String> conflicts) {

        public SubEvidence {
            references = references == null ? List.of() : List.copyOf(references);
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }

        public boolean hasEvidence() {
            return !references.isEmpty();
        }
    }

    /** Minimal citation reference of a sub-question hit. */
    public record Reference(long chunkId, long docId, String title, String headingPath,
            String citation) {
    }

    /**
     * @param complete         every sub-question and the primary question are answerable
     * @param covered          sub-questions with an answerable verdict (not merely hits)
     * @param total            sub-questions evaluated
     * @param missingProducts  sub-questions without answerable evidence
     * @param status           {@link #STATUS_COMPLETE}, {@link #STATUS_PARTIAL} or
     *                         {@link #STATUS_INSUFFICIENT}
     * @param primaryAnswerable whether the primary question itself is answerable
     * @param withHits         sub-questions with at least one reference, answerable or not
     */
    public record Aggregate(boolean complete, int covered, int total,
            List<String> missingProducts, List<SubEvidence> subQuestions, String status,
            boolean primaryAnswerable, int withHits) {

        public Aggregate {
            missingProducts = missingProducts == null ? List.of()
                    : List.copyOf(missingProducts);
            subQuestions = subQuestions == null ? List.of() : List.copyOf(subQuestions);
        }

        /** Compatibility constructor for callers that predate the diagnostic fields. */
        public Aggregate(boolean complete, int covered, int total,
                List<String> missingProducts, List<SubEvidence> subQuestions, String status) {
            this(complete, covered, total, missingProducts, subQuestions, status, false,
                    countWithHits(subQuestions));
        }

        /** True when some answerable evidence exists but the answer is not complete. */
        public boolean partial() {
            return !complete && (primaryAnswerable || covered > 0);
        }
    }

    private static int countWithHits(List<SubEvidence> subQuestions) {
        if (subQuestions == null) {
            return 0;
        }
        int count = 0;
        for (SubEvidence sub : subQuestions) {
            if (sub != null && sub.hasEvidence()) {
                count++;
            }
        }
        return count;
    }

    private MultiProductEvidence() {
    }

    /** One scoped sub-question result; at most three references are kept. */
    public static SubEvidence sub(String product, String query, SearchResult result) {
        List<Reference> references = new ArrayList<>();
        for (SearchHit hit : result.hits()) {
            if (references.size() >= 3) {
                break;
            }
            references.add(new Reference(hit.chunkId(), hit.docId(), hit.title(),
                    hit.headingPath(), hit.citation()));
        }
        double coverage = result.answerable() ? 1.0 : references.isEmpty() ? 0.0 : 0.5;
        return new SubEvidence(product, query, result.answerable(),
                result.answerabilityStatus(), result.answerabilityReason(),
                references, coverage, List.of());
    }

    /** A sub-question whose retrieval failed; it counts as uncovered, not as evidence. */
    public static SubEvidence failed(String product, String query, String reason) {
        return new SubEvidence(product, query, false, "error", reason, List.of(), 0.0,
                List.of());
    }

    public static Aggregate aggregate(boolean primaryAnswerable, List<SubEvidence> subQuestions) {
        List<SubEvidence> subs = subQuestions == null ? List.of() : List.copyOf(subQuestions);
        List<String> missing = new ArrayList<>();
        int covered = 0;
        int withHits = 0;
        for (SubEvidence sub : subs) {
            if (sub.hasEvidence()) {
                withHits++;
            }
            if (sub.answerable()) {
                covered++;
            } else {
                missing.add(sub.product());
            }
        }
        boolean complete = primaryAnswerable && !subs.isEmpty() && missing.isEmpty();
        String status;
        if (complete) {
            status = STATUS_COMPLETE;
        } else if (primaryAnswerable || covered > 0) {
            status = STATUS_PARTIAL;
        } else {
            status = STATUS_INSUFFICIENT;
        }
        return new Aggregate(complete, covered, subs.size(), missing, subs, status,
                primaryAnswerable, withHits);
    }
}
