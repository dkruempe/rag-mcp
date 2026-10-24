package org.example.kb.domain.norm;

import java.util.List;

public record NormSection(
        int level,
        String heading,
        String anchor,
        Integer pageFrom,
        Integer pageTo,
        List<NormBlock> blocks) {

    public NormSection {
        if (level < 1) {
            level = 1;
        }
        if (level > 6) {
            level = 6;
        }
        heading = heading == null ? "" : heading.strip();
        blocks = List.copyOf(blocks);
    }
}
