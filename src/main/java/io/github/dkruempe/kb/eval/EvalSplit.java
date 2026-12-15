package io.github.dkruempe.kb.eval;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic tune/validate split for gold question sets. A question id is
 * assigned by the parity of the first byte of
 * {@code SHA-256(seed + ":" + id)}: the same id and seed always land in the
 * same half, and {@code tune} plus {@code validate} are disjoint and together
 * cover every question.
 */
public final class EvalSplit {

    public static final String OFF = "off";
    public static final String TUNE = "tune";
    public static final String VALIDATE = "validate";

    private EvalSplit() {
    }

    public static List<EvalQuestion> filter(List<EvalQuestion> questions, String split, long seed) {
        String normalized = split == null ? OFF : split.strip().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case OFF, "" -> questions;
            case TUNE -> questions.stream()
                    .filter(question -> isTune(question.id(), seed))
                    .toList();
            case VALIDATE -> questions.stream()
                    .filter(question -> !isTune(question.id(), seed))
                    .toList();
            default -> throw new IllegalArgumentException("Unknown kb.eval.split value '" + split
                    + "'; expected one of: off, tune, validate");
        };
    }

    public static boolean isTune(String id, long seed) {
        byte[] digest = digest(seed + ":" + id);
        return (digest[0] & 1) == 0;
    }

    private static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
