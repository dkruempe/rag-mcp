package io.github.dkruempe.kb.domain.norm;

import java.util.List;

public record NormDoc(
        String externalId,
        String uri,
        String title,
        String product,
        String productVersion,
        String lang,
        String licenseTag,
        String mime,
        List<NormSection> sections) {

    public NormDoc {
        title = title == null || title.isBlank() ? "Untitled" : title.strip();
        sections = List.copyOf(sections);
    }
}
