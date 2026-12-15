package io.github.dkruempe.kb.answer;

/** One cited passage available to the generator and the verifier. */
public record Evidence(long chunkId, long docId, String title, String citation, String text) {
}
