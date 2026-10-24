package org.example.kb.domain;

/** German-to-English query expansion term, optionally scoped to a product. */
public record TermAlias(String termDe, String termEn, String product) {
}
