package org.example.kb.ingest.present;

import org.example.kb.ingest.ChunkDraft;
import org.example.kb.present.ChunkBodyRenderer;

/**
 * Pre-renders the display fragment for a PDF chunk at ingest. PDF chunks do
 * not have source lines, but their {@code kind} and text still carry the
 * layout structure: code keeps indentation, tables keep columns and lists keep
 * their item boundaries. Graphics stay in the existing page PDF viewer.
 */
public final class PdfChunkPresentationRenderer {

    private PdfChunkPresentationRenderer() {
    }

    public static String render(ChunkDraft chunk) {
        if (chunk == null || chunk.text() == null || chunk.text().isBlank()) {
            return "";
        }
        return ChunkBodyRenderer.render(chunk.text(), chunk.kind());
    }
}
