import { useMemo, useState } from "react";
import type { ReactNode } from "react";
import { Link } from "react-router-dom";
import { fetchStatus } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { formatAge, formatDate, formatNumber, formatPercent } from "../../utils/format";
import { Callout, ErrorState, LoadingState, StatusBadge } from "../../components/ui";
import { MetricCard } from "../../components/tables/MetricCard";
import { PageHeader } from "../../components/layout/PageHeader";

const ISO_TIMESTAMP = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?Z?$/;

const GROUPS: Array<{ label: string; test: RegExp }> = [
  { label: "Build and runtime", test: /build|version|uptime|started|memory|jvm|pid|ready|status/i },
  { label: "Database", test: /derby|h2|database|db_|_db/i },
  { label: "Index", test: /lucene|index|ann_|segment|vector/i },
  { label: "Embedding and corpus", test: /embed|onnx|model|dedup|corpus|coverage/i },
  { label: "Ingestion and scheduler", test: /ingest|scheduler|schedule|next_run|job|source|sync/i },
  { label: "Query quality", test: /query|hit|answer|latency|p50|p95|eval|recall/i },
];

function searchable(value: unknown): string {
  if (value == null) {
    return "";
  }
  if (typeof value === "string" || typeof value === "number" || typeof value === "boolean") {
    return String(value);
  }
  try {
    return JSON.stringify(value) ?? "";
  } catch {
    return "";
  }
}

function groupFor(key: string): string {
  return GROUPS.find((group) => group.test.test(key))?.label ?? "Other";
}

/**
 * Renders a diagnostic value without ever falling back to String(object).
 * Objects and arrays become nested lists; timestamps become local dates;
 * absent values become an explicit dash.
 */
function renderValue(value: unknown): ReactNode {
  if (value == null || value === "") {
    return <span className="text-muted">–</span>;
  }
  if (typeof value === "boolean") {
    return value ? "Yes" : "No";
  }
  if (typeof value === "number") {
    return Number.isFinite(value) ? value.toLocaleString() : String(value);
  }
  if (typeof value === "string") {
    if (ISO_TIMESTAMP.test(value)) {
      return formatDate(value);
    }
    return <span className="mono">{value}</span>;
  }
  if (Array.isArray(value)) {
    if (value.length === 0) {
      return <span className="text-muted">–</span>;
    }
    return (
      <ul className="detail-list">
        {value.map((entry, index) => (
          <li key={index}>{renderValue(entry)}</li>
        ))}
      </ul>
    );
  }
  if (typeof value === "object") {
    const entries = Object.entries(value as Record<string, unknown>);
    if (entries.length === 0) {
      return <span className="text-muted">–</span>;
    }
    return (
      <dl className="detail-nested">
        {entries.map(([key, entry]) => (
          <div key={key}>
            <dt>{key}</dt>
            <dd>{renderValue(entry)}</dd>
          </div>
        ))}
      </dl>
    );
  }
  return searchable(value);
}

export function StatusPage() {
  const status = useApi("status", fetchStatus);
  const [filter, setFilter] = useState("");

  const details = useMemo(() => status.data?.status.details ?? {}, [status.data]);
  const grouped = useMemo(() => {
    const term = filter.trim().toLowerCase();
    const map = new Map<string, Array<[string, unknown]>>();
    for (const [key, value] of Object.entries(details).sort(([a], [b]) => a.localeCompare(b))) {
      if (
        term &&
        !key.toLowerCase().includes(term) &&
        !searchable(value).toLowerCase().includes(term)
      ) {
        continue;
      }
      const group = groupFor(key);
      const rows = map.get(group) ?? [];
      rows.push([key, value]);
      map.set(group, rows);
    }
    return Array.from(map.entries());
  }, [details, filter]);

  if (status.loading && !status.data) {
    return <LoadingState label="Checking runtime status…" />;
  }
  if (status.error || !status.data) {
    return (
      <ErrorState
        title="Status unavailable"
        action={
          <button className="button secondary" type="button" onClick={status.reload}>
            Retry
          </button>
        }
      >
        {status.error ?? "No status was returned."}
      </ErrorState>
    );
  }

  const { status: runtime, stats, capturedAt, stale } = status.data;
  const detailCount = Object.keys(details).length;

  return (
    <div className="stack">
      <PageHeader
        eyebrow="System"
        title={`Knowledge base is ${runtime.status.toLowerCase()}`}
        lead={runtime.nextStep}
        actions={
          <Link className="button secondary" to="/">
            Back to dashboard
          </Link>
        }
      />
      <section className="status-banner" aria-label="Runtime status">
        <div>
          <p className="eyebrow">Runtime status</p>
          <h2>{runtime.status}</h2>
          <p className="card-subtitle">Checked {formatDate(capturedAt)}</p>
        </div>
        <div className="status-facts">
          <StatusBadge status={runtime.status} />
          {stale && <StatusBadge status="STALE" tone="warning" />}
          {stale && (
            <span className="text-muted">
              Counts {formatAge(capturedAt)} old · cached snapshot; the runtime status above is
              current.
            </span>
          )}
        </div>
      </section>
      {runtime.reasons.length > 0 && (
        <Callout
          tone={runtime.status === "DOWN" ? "danger" : "warning"}
          title={`Runtime is ${runtime.status.toLowerCase()}`}
        >
          <ul>
            {runtime.reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </Callout>
      )}
      {stats ? (
        <div className="metric-grid">
          <MetricCard label="Documents" value={formatNumber(stats.documents)} />
          <MetricCard label="Chunks" value={formatNumber(stats.chunks)} />
          <MetricCard
            label="Indexed"
            value={stats.indexedChunks < 0 ? "unknown" : formatNumber(stats.indexedChunks)}
          />
          <MetricCard
            label="Embedding"
            value={stats.embeddingAvailable ? "available" : "keyword fallback"}
            hint={stats.embeddingModel}
          />
          <MetricCard label="Failed documents" value={formatNumber(stats.failedDocuments)} />
          <MetricCard
            label="Embedding coverage"
            value={formatPercent(stats.embeddingCoverageRatio, 1)}
          />
          <MetricCard label="Queries" value={formatNumber(stats.queryCount)} />
          <MetricCard
            label="p95 latency"
            value={
              stats.onlineMetrics?.latencyP95Ms ? `${stats.onlineMetrics.latencyP95Ms} ms` : "–"
            }
          />
        </div>
      ) : (
        <Callout tone="warning" title="Statistics unavailable">
          Runtime status is available, but document and index counters could not be read.
        </Callout>
      )}

      <section className="card" aria-labelledby="details-heading">
        <div className="card-header">
          <div>
            <h2 id="details-heading">Diagnostic details</h2>
            <p className="card-subtitle" role="status" aria-live="polite">
              {filter.trim()
                ? `${grouped.reduce((count, [, rows]) => count + rows.length, 0)} of ${detailCount} detail values match “${filter.trim()}”.`
                : `${detailCount} values grouped by subsystem. Empty values are shown as “–”.`}
            </p>
          </div>
          <label className="field status-filter">
            <span className="field-label">Filter details</span>
            <input
              className="control"
              type="search"
              value={filter}
              placeholder="e.g. lucene, scheduler"
              onChange={(event) => setFilter(event.target.value)}
            />
          </label>
        </div>
        {grouped.length === 0 ? (
          <p className="field-hint">No detail matches “{filter}”.</p>
        ) : (
          <div className="detail-groups">
            {grouped.map(([group, rows]) => (
              <details className="detail-group" key={group} open>
                <summary>
                  {group} <span className="detail-count">{rows.length}</span>
                </summary>
                <dl className="key-value-list">
                  {rows.map(([key, value]) => (
                    <div className="key-value-row" key={key}>
                      <dt className="mono">{key}</dt>
                      <dd>{renderValue(value)}</dd>
                    </div>
                  ))}
                </dl>
              </details>
            ))}
          </div>
        )}
      </section>
    </div>
  );
}
