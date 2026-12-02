package io.github.dkruempe.kb.search;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

/**
 * Serialised answerability model: standardised logistic regression followed by
 * Platt scaling.
 *
 * <p>The model is deliberately data-only (a properties file on the classpath).
 * If the file is missing, malformed or shorter than {@link
 * AnswerabilityFeatures#NAMES}, {@link #defaultModel()} returns empty and the
 * search path keeps the v1 gate. A calibration file must never be able to break
 * search.
 */
public final class AnswerabilityModel {

    public static final String METHOD = "logistic_platt";
    public static final String RESOURCE = "eval/answerability-model.properties";

    private static final double MIN_PROBABILITY = 1e-6;
    private static final double MAX_PROBABILITY = 1.0 - 1e-6;

    private static volatile Optional<AnswerabilityModel> cached;

    private final double[] means;
    private final double[] deviations;
    private final double[] weights;
    private final double intercept;
    private final double plattA;
    private final double plattB;
    private final double threshold;
    private final Properties metadata;

    public AnswerabilityModel(double[] means, double[] deviations, double[] weights,
            double intercept, double plattA, double plattB, double threshold,
            Properties metadata) {
        int width = AnswerabilityFeatures.NAMES.size();
        if (means.length != width || deviations.length != width || weights.length != width) {
            throw new IllegalArgumentException(
                    "model must have " + width + " feature parameters");
        }
        if (!(threshold > 0.0 && threshold < 1.0)) {
            throw new IllegalArgumentException("threshold must be in (0,1): " + threshold);
        }
        this.means = means.clone();
        this.deviations = deviations.clone();
        this.weights = weights.clone();
        this.intercept = intercept;
        this.plattA = plattA;
        this.plattB = plattB;
        this.threshold = threshold;
        this.metadata = new Properties();
        if (metadata != null) {
            this.metadata.putAll(metadata);
        }
    }

    public double threshold() {
        return threshold;
    }

    public double mean(int index) {
        return means[index];
    }

    public double deviation(int index) {
        return deviations[index];
    }

    public double weight(int index) {
        return weights[index];
    }

    public double intercept() {
        return intercept;
    }

    public double plattA() {
        return plattA;
    }

    public double plattB() {
        return plattB;
    }

    public String method() {
        return METHOD;
    }

    public Properties metadata() {
        return metadata;
    }

    /** Raw logistic score before Platt scaling. */
    public double logit(AnswerabilityFeatures features) {
        double[] values = features.values();
        double z = intercept;
        for (int i = 0; i < weights.length; i++) {
            double sd = deviations[i] == 0.0 ? 1.0 : deviations[i];
            z += weights[i] * ((values[i] - means[i]) / sd);
        }
        return z;
    }

    /** Calibrated probability that the page answers the question. */
    public double probability(AnswerabilityFeatures features) {
        double z = logit(features);
        double scaled = plattA * z + plattB;
        double probability = 1.0 / (1.0 + Math.exp(-scaled));
        return Math.max(MIN_PROBABILITY, Math.min(MAX_PROBABILITY, probability));
    }

    public boolean answerable(AnswerabilityFeatures features) {
        return probability(features) >= threshold;
    }

    /** Loads and caches the classpath model; empty when unavailable or invalid. */
    public static Optional<AnswerabilityModel> defaultModel() {
        Optional<AnswerabilityModel> local = cached;
        if (local == null) {
            local = loadResource(RESOURCE);
            cached = local;
        }
        return local;
    }

    /** Test and tooling hook; production uses {@link #defaultModel()}. */
    public static Optional<AnswerabilityModel> loadResource(String resource) {
        ClassLoader loader = AnswerabilityModel.class.getClassLoader();
        try (InputStream stream = loader.getResourceAsStream(resource)) {
            if (stream == null) {
                return Optional.empty();
            }
            Properties properties = new Properties();
            properties.load(stream);
            return parse(properties);
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public static Optional<AnswerabilityModel> parse(Properties properties) {
        try {
            List<String> names = List.of(
                    properties.getProperty("feature.names", "").split(","));
            if (!names.equals(AnswerabilityFeatures.NAMES)) {
                return Optional.empty();
            }
            int width = names.size();
            double[] means = new double[width];
            double[] deviations = new double[width];
            double[] weights = new double[width];
            for (int i = 0; i < width; i++) {
                means[i] = Double.parseDouble(required(properties, "feature." + i + ".mean"));
                deviations[i] = Double.parseDouble(required(properties, "feature." + i + ".sd"));
                weights[i] = Double.parseDouble(required(properties, "feature." + i + ".weight"));
            }
            return Optional.of(new AnswerabilityModel(
                    means,
                    deviations,
                    weights,
                    Double.parseDouble(required(properties, "intercept")),
                    Double.parseDouble(required(properties, "platt.a")),
                    Double.parseDouble(required(properties, "platt.b")),
                    Double.parseDouble(required(properties, "threshold")),
                    properties));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    private static String required(Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("missing model property: " + key);
        }
        return value.strip();
    }
}
