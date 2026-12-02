package io.github.dkruempe.kb.store;

import java.time.Instant;

/**
 * One persisted metric value. Rows written by a single snapshot run share the
 * same {@code capturedAt}; {@code source}+{@code scope} select the writer
 * (for example {@code kb}/{@code instance} or {@code junit}/{@code test}).
 *
 * @param attributes optional JSON for source-specific payloads that should not
 *                   grow the table by one column per adapter
 */
public record MetricSnapshot(
        Long id,
        Instant capturedAt,
        String scope,
        String source,
        String metric,
        Double value,
        String textValue,
        String unit,
        String attributes) {

    public MetricSnapshot(Instant capturedAt, String scope, String source, String metric,
            Double value, String textValue, String unit, String attributes) {
        this(null, capturedAt, scope, source, metric, value, textValue, unit, attributes);
    }
}
