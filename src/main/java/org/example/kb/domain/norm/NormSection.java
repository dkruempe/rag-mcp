package org.example.kb.domain.norm;

import java.util.List;

public record NormSection(
        int level,
        String heading,
        String anchor,
        Integer pageFrom,
        Integer pageTo,
        List<NormBlock> blocks,
        List<BlockPage> blockPages) {

    /**
     * Page range of one block. {@code pageTo} is usually equal to
     * {@code pageFrom}; it is larger for a table that spans multiple pages.
     */
    public record BlockPage(Integer pageFrom, Integer pageTo) {
    }

    public NormSection {
        if (level < 1) {
            level = 1;
        }
        if (level > 6) {
            level = 6;
        }
        heading = heading == null ? "" : heading.strip();
        blocks = List.copyOf(blocks);
        blockPages = blockPages == null ? List.of() : List.copyOf(blockPages);
    }

    /** Compatibility constructor for sections without per-block page ranges. */
    public NormSection(int level, String heading, String anchor, Integer pageFrom, Integer pageTo,
            List<NormBlock> blocks) {
        this(level, heading, anchor, pageFrom, pageTo, blocks, List.of());
    }
}
