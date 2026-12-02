package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.Properties;

import org.junit.jupiter.api.Test;

class AnswerabilityModelTest {

    @Test
    void defaultModelIsShippedAndProducesCalibratedProbabilities() {
        Optional<AnswerabilityModel> model = AnswerabilityModel.defaultModel();

        assertThat(model).isPresent();
        assertThat(model.get().threshold()).isBetween(0.5, 0.999);
        double low = model.get().probability(AnswerabilityFeatures.empty(false));
        double high = model.get().probability(new AnswerabilityFeatures(
                1.0, 1.0, 1.0, 0.95, 1.0, 1.0, 0.0, 8.0));
        assertThat(low).isBetween(0.0, 1.0);
        assertThat(high).isBetween(0.0, 1.0);
        assertThat(high).isGreaterThan(low);
    }

    @Test
    void roundTripsThroughTheSerialisedProperties() {
        AnswerabilityModel model = new AnswerabilityModel(
                new double[] {0.5, 0.5, 0.5, 0.7, 0.0, 0.0, 0.0, 5.0},
                new double[] {0.3, 0.3, 0.5, 0.2, 1.0, 1.0, 1.0, 2.0},
                new double[] {2.0, 1.5, -0.5, 1.0, 0.2, 0.1, 0.3, -0.2},
                -1.0, 1.1, -0.2, 0.8, null);

        Optional<AnswerabilityModel> parsed = AnswerabilityModel.parse(
                io.github.dkruempe.kb.eval.AnswerabilityCalibrator.toProperties(model));

        assertThat(parsed).isPresent();
        AnswerabilityFeatures features = new AnswerabilityFeatures(
                0.9, 0.8, 1.0, 0.85, 0.5, 1.0, 0.0, 6.0);
        assertThat(parsed.get().probability(features))
                .isCloseTo(model.probability(features), org.assertj.core.api.Assertions.within(1e-6));
        assertThat(parsed.get().threshold()).isEqualTo(0.8);
    }

    @Test
    void malformedOrMissingModelsDegradeToEmpty() {
        assertThat(AnswerabilityModel.loadResource("eval/does-not-exist.properties")).isEmpty();

        Properties broken = new Properties();
        broken.setProperty("feature.names", "only,one");
        assertThat(AnswerabilityModel.parse(broken)).isEmpty();

        Properties wrongShape = new Properties();
        wrongShape.setProperty("feature.names",
                String.join(",", AnswerabilityFeatures.NAMES));
        assertThat(AnswerabilityModel.parse(wrongShape)).isEmpty();
    }
}
