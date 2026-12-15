package io.github.dkruempe.kb.search;

/** Published after a ranking profile was committed or deleted. */
public record RankingProfileChangedEvent(String product) {
}
