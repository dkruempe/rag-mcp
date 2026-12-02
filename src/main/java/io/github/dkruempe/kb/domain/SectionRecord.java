package io.github.dkruempe.kb.domain;

public record SectionRecord(
        long id,
        long docId,
        Long parentId,
        int ordinal,
        int level,
        String headingPath,
        String anchor,
        Integer pageFrom,
        Integer pageTo) {
}
