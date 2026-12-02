package io.github.dkruempe.kb.domain.norm;

import java.util.List;

public record NormSection(
        int level,
        String heading,
        String anchor,
        Integer pageFrom,
        Integer pageTo,
        List<NormBlock> blocks,
        List<BlockPage> blockPages,
        List<BlockSource> blockSources) {

    /**
     * Page range of one block. {@code pageTo} is usually equal to
     * {@code pageFrom}; it is larger for a table that spans multiple pages.
     */
    public record BlockPage(Integer pageFrom, Integer pageTo) {
    }

    /**
     * 1-based source-file line range of one block. Only text-oriented parsers
     * fill this; PDF and HTML parsers leave it empty because they have no
     * stable source line numbers.
     */
    public record BlockSource(Integer lineFrom, Integer lineTo) {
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
        blockSources = blockSources == null ? List.of() : List.copyOf(blockSources);
    }

    /** Compatibility constructor for sections without per-block page ranges. */
    public NormSection(int level, String heading, String anchor, Integer pageFrom, Integer pageTo,
            List<NormBlock> blocks) {
        this(level, heading, anchor, pageFrom, pageTo, blocks, List.of(), List.of());
    }

    /** Compatibility constructor for sections with page ranges but no source lines. */
    public NormSection(int level, String heading, String anchor, Integer pageFrom, Integer pageTo,
            List<NormBlock> blocks, List<BlockPage> blockPages) {
        this(level, heading, anchor, pageFrom, pageTo, blocks, blockPages, List.of());
    }
}
