package io.github.dkruempe.kb.ingest.chunk;

/**
 * Cheap, deterministic token estimate for chunk sizing.
 *
 * <p>We deliberately avoid a model-specific tokenizer: ingestion must work for
 * arbitrary languages and must not depend on a tokenizer artifact. Four
 * non-whitespace characters per token is close enough for a size budget and is
 * stable across runs.
 */
public final class TokenCounter {

    private static final double CHARS_PER_TOKEN = 4.0;

    private TokenCounter() {
    }

    /**
     * @return {@code 0} for {@code null}, empty or whitespace-only text,
     *         otherwise at least {@code 1}
     */
    public static int count(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        long nonWhitespace = text.codePoints()
                .filter(codePoint -> !Character.isWhitespace(codePoint))
                .count();
        return Math.max(1, (int) Math.ceil(nonWhitespace / CHARS_PER_TOKEN));
    }
}
