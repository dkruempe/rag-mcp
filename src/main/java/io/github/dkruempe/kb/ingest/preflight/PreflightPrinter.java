package io.github.dkruempe.kb.ingest.preflight;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Stable, grep-friendly rendering of a {@link PreflightReport}. Every document
 * line is one line; chunk bodies are collapsed and truncated by the service.
 */
public final class PreflightPrinter {

    private PreflightPrinter() {
    }

    public static List<String> lines(PreflightReport report, boolean preview) {
        String mode = preview ? "preview" : "preflight";
        List<String> lines = new ArrayList<>();
        for (PreflightReport.SourcePreflight source : report.sources()) {
            lines.add(String.format(Locale.ROOT,
                    "%s: source=%s kind=%s candidates=%d inspected=%d ok=%d errors=%d "
                            + "chunks=%d sections=%d",
                    mode, source.name(), source.kind(), source.candidatesDiscovered(),
                    source.candidatesInspected(), source.ok(), source.errors(),
                    source.chunks(), source.sections()));

            for (PreflightReport.DocumentPreflight document : source.documents()) {
                lines.add(String.format(Locale.ROOT,
                        "  %-5s chunks=%d sections=%d tokens=%d  %s  (%s, %s)",
                        document.ok() ? "ok" : "error", document.chunks(),
                        document.sections(), document.tokens(), document.title(),
                        document.externalId(), document.mime() == null
                                || document.mime().isBlank() ? "-" : document.mime()));
                if (!document.ok()) {
                    lines.add("    " + document.error());
                }
                if (preview) {
                    for (PreflightReport.ChunkPreview chunk : document.previews()) {
                        lines.add(String.format(Locale.ROOT,
                                "  chunk %d  lines=%d-%d kind=%s tokens=%d  %s",
                                chunk.ordinal() + 1, chunk.lineStart(), chunk.lineEnd(),
                                chunk.kind(), chunk.tokens(), chunk.headingPath()));
                        lines.add("    " + chunk.text());
                    }
                }
            }
        }
        return List.copyOf(lines);
    }
}
