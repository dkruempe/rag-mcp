package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.index.LuceneSearchIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Opt-in accuracy audit for the product evidence layer. It reads a Lucene index
 * from {@code -Dkb.audit.home} (default {@code ./data}) and compares the
 * decision with the gold product of the holdout and IBM sets, restricted to
 * questions that name no product (those are the ones the layer decides).
 *
 * <p>Never run against a home that {@code serve} currently holds.</p>
 *
 * <pre>
 * mvn -B -ntp -Dtest=ProductEvidenceAuditTest -Dkb.audit.product-evidence=true \
 *   -Dkb.audit.home=/home/dominik/kb-audit-home test
 * </pre>
 */
@EnabledIfSystemProperty(named = "kb.audit.product-evidence", matches = "true")
class ProductEvidenceAuditTest {

    private static final Path EVAL_DIR = Path.of("src/main/resources/eval");

    @Test
    void measuresAssignmentAccuracyAmbiguityAndConflicts() throws Exception {
        String home = System.getProperty("kb.audit.home", "./data");
        KbProperties properties = new KbProperties();
        properties.setHome(home);
        properties.getIndex().setPath(Path.of(home, "lucene").toString());
        properties.getEmbedding().setDim(384);

        int assigned = 0;
        int correct = 0;
        int labeledAssigned = 0;
        int labeledCorrect = 0;
        int unlabeledAssigned = 0;
        int ambiguous = 0;
        int weak = 0;
        int none = 0;
        int conflicts = 0;
        int considered = 0;
        List<String> errors = new ArrayList<>();

        try (LuceneSearchIndex index = new LuceneSearchIndex(properties)) {
            EvalSetLoader loader = new EvalSetLoader();
            for (String name : List.of("holdout/questions-holdout.yaml", "questions-ibm.yaml")) {
                for (EvalQuestion question : loader.load(EVAL_DIR.resolve(name)).questions()) {
                    if (ProductScope.detectProducts(question.question()).size() > 0) {
                        continue;
                    }
                    considered++;
                    List<String> tokens = new ArrayList<>(
                            Answerability.contentTokens(question.question()));
                    ProductEvidence.Decision decision = ProductEvidence.analyze(null, tokens,
                            index.productTermStats(tokens), ProductEvidence.Config.DEFAULT);
                    switch (decision.strength()) {
                        case CLEAR -> assigned++;
                        case AMBIGUOUS -> ambiguous++;
                        case WEAK -> weak++;
                        case CONFLICT -> conflicts++;
                        default -> none++;
                    }
                    if (decision.scoped()) {
                        boolean hasGoldProduct = question.product() != null;
                        boolean matches = ProductScope.appliesToScope(question.product(),
                                decision.product())
                                || (ProductScope.isDb2Alias(decision.product())
                                        && ProductScope.isDb2Platform(question.product()))
                                || (ProductScope.isDb2Platform(decision.product())
                                        && "db2".equals(ProductScope.normalize(question.product())));
                        if (matches) {
                            correct++;
                        } else {
                            errors.add(question.id() + ": " + decision.product() + " != "
                                    + question.product());
                        }
                        if (hasGoldProduct) {
                            labeledAssigned++;
                            if (matches) {
                                labeledCorrect++;
                            }
                        } else {
                            unlabeledAssigned++;
                        }
                    }
                }
            }
        }
        System.out.printf(java.util.Locale.ROOT,
                "product-evidence audit: considered=%d assigned=%d correct=%d accuracy=%s "
                        + "labeled_assigned=%d labeled_correct=%d labeled_accuracy=%s "
                        + "unlabeled_assigned=%d ambiguous=%d weak=%d none=%d conflicts=%d%n",
                considered, assigned, correct,
                assigned == 0 ? "n/a" : String.format(java.util.Locale.ROOT, "%.4f",
                        (double) correct / assigned),
                labeledAssigned, labeledCorrect,
                labeledAssigned == 0 ? "n/a" : String.format(java.util.Locale.ROOT, "%.4f",
                        (double) labeledCorrect / labeledAssigned),
                unlabeledAssigned, ambiguous, weak, none, conflicts);
        errors.stream().limit(20).forEach(error -> System.out.println("  " + error));

        assertThat(considered).isPositive();
        assertThat(assigned).isPositive();
        // A precision floor, not a tuning target: the layer must be mostly right
        // when it commits, otherwise scoping would be a guess.
        assertThat((double) correct / assigned).isGreaterThanOrEqualTo(0.75);
        assertThat((double) labeledCorrect / labeledAssigned).isGreaterThanOrEqualTo(0.75);
    }
}
