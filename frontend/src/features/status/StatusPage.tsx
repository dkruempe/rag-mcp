import { fetchStatus } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { formatDate, formatNumber, formatPercent } from "../../utils/format";
import { Callout, ErrorState, LoadingState, StatusBadge } from "../../components/ui";
import { MetricCard } from "../../components/tables/MetricCard";
import { PageHeader } from "../../components/layout/PageHeader";
import { Link } from "react-router-dom";

export function StatusPage() {
  const status = useApi("status", fetchStatus);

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
      <section className="status-banner">
        <div>
          <p className="eyebrow">Runtime status</p>
          <h2>{runtime.status}</h2>
          <p className="card-subtitle">Checked {formatDate(capturedAt)}</p>
        </div>
        <div className="status-facts">
          <StatusBadge status={runtime.status} />
          {stale && <StatusBadge status="STALE" tone="warning" />}
        </div>
      </section>
      {runtime.reasons.length > 0 && (
        <Callout tone="warning" title="Reasons">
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
      <section className="card">
        <h2>Details</h2>
        <dl className="key-value-list">
          {Object.entries(runtime.details).map(([key, value]) => (
            <div className="key-value-row" key={key}>
              <dt>{key}</dt>
              <dd className="mono">{String(value)}</dd>
            </div>
          ))}
        </dl>
      </section>
    </div>
  );
}
