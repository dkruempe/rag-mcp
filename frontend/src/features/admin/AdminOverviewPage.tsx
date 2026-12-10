import { Link } from "react-router-dom";
import { fetchOverview } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { usePolling } from "../../hooks/usePolling";
import { formatAge, formatDate, formatNumber, formatPercent, jobTone } from "../../utils/format";
import { Callout, EmptyState, ErrorState, LoadingState, StatusBadge } from "../../components/ui";
import { MetricCard } from "../../components/tables/MetricCard";
import { PageHeader } from "../../components/layout/PageHeader";
import { JobLauncher } from "./JobLauncher";

export function AdminOverviewPage() {
  const overview = useApi("admin:overview", fetchOverview);
  const anyRunning = overview.data?.jobs.some((job) => job.running) ?? false;
  usePolling(anyRunning, overview.reload);

  if (overview.loading && !overview.data) {
    return <LoadingState label="Loading admin overview…" />;
  }
  if (overview.error || !overview.data) {
    return (
      <ErrorState
        title="Admin overview unavailable"
        action={
          <button className="button secondary" type="button" onClick={overview.reload}>
            Retry
          </button>
        }
      >
        {overview.error ?? "No data was returned."}
      </ErrorState>
    );
  }

  const data = overview.data;
  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Operations"
        lead="Run ingestion and maintenance jobs, manage sources and documents, and keep an eye on recent results."
        actions={
          <>
            <Link className="button primary" to="/admin/sources/new">
              Add a source
            </Link>
            <Link className="button secondary" to="/admin/evals">
              Evaluation Lab
            </Link>
          </>
        }
      />

      <section className="status-banner">
        <div>
          <p className="eyebrow">Runtime</p>
          <h2>Knowledge base is {data.status.status.toLowerCase()}</h2>
          <p className="card-subtitle">{data.status.nextStep}</p>
        </div>
        <div className="status-facts">
          <StatusBadge status={data.status.status} />
          {data.stale && (
            <span
              className="text-muted"
              title="Document and index counts come from a cached snapshot. The runtime status itself is current; open a job or reload to recompute the counts."
            >
              Stats {formatAge(data.capturedAt)}
            </span>
          )}
          <span>{formatDate(data.capturedAt)}</span>
        </div>
      </section>

      {data.stats && (
        <div className="metric-grid">
          <MetricCard label="Documents" value={formatNumber(data.stats.documents)} />
          <MetricCard label="Chunks" value={formatNumber(data.stats.chunks)} />
          <MetricCard
            label="Indexed"
            value={
              data.stats.indexedChunks < 0 ? "unknown" : formatNumber(data.stats.indexedChunks)
            }
          />
          <MetricCard
            label="Embedding"
            value={data.stats.embeddingAvailable ? "available" : "fallback"}
            hint={data.stats.embeddingModel}
          />
          <MetricCard label="Failed" value={formatNumber(data.stats.failedDocuments)} />
          <MetricCard
            label="Coverage"
            value={
              data.stats.chunks > 0 ? formatPercent(data.stats.embeddingCoverageRatio, 1) : "–"
            }
          />
        </div>
      )}

      <JobLauncher sources={data.sources} />

      <section className="card">
        <div className="card-header">
          <div>
            <h2>Active and recent jobs</h2>
            <p className="card-subtitle">Newest first. Running jobs block other mutating jobs.</p>
          </div>
          <Link className="button secondary" to="/admin/jobs">
            All jobs
          </Link>
        </div>
        {data.jobs.length === 0 ? (
          <EmptyState title="No admin jobs yet">Start one above.</EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">Admin jobs</caption>
              <thead>
                <tr>
                  <th scope="col">Type</th>
                  <th scope="col">Status</th>
                  <th scope="col">Progress</th>
                  <th scope="col">Message</th>
                  <th scope="col">Action</th>
                </tr>
              </thead>
              <tbody>
                {data.jobs.slice(0, 8).map((job) => (
                  <tr key={job.id}>
                    <td>
                      <Link to={`/admin/jobs/${job.id}`}>{job.type}</Link>
                      <span className="cell-sub mono">{job.id}</span>
                    </td>
                    <td>
                      <StatusBadge status={job.status} tone={jobTone(job.status)} />
                    </td>
                    <td>
                      {job.total > 0 ? `${job.processed}/${job.total} (${job.percent}%)` : "–"}
                    </td>
                    <td>{job.message}</td>
                    <td>
                      <Link className="button-link" to={`/admin/jobs/${job.id}`}>
                        Details
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="card">
        <div className="card-header">
          <div>
            <h2>Sources</h2>
            <p className="card-subtitle">
              Configured ingest sources. Open a source to test, edit or ingest it.
            </p>
          </div>
          <Link className="button secondary" to="/admin/sources">
            Manage sources
          </Link>
        </div>
        {data.sources.length === 0 ? (
          <EmptyState title="No sources configured">
            <Link to="/admin/sources/new">Add the first source</Link>.
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">Configured sources</caption>
              <thead>
                <tr>
                  <th scope="col">Name</th>
                  <th scope="col">Kind</th>
                  <th scope="col">Status</th>
                  <th scope="col">Docs</th>
                  <th scope="col">Last sync</th>
                </tr>
              </thead>
              <tbody>
                {data.sources.map((source) => (
                  <tr key={source.id}>
                    <td>
                      <Link to={`/admin/sources/${source.id}`}>{source.name}</Link>
                    </td>
                    <td>{source.kind}</td>
                    <td>
                      <StatusBadge status={source.enabled ? "ENABLED" : "DISABLED"} />
                    </td>
                    <td>{formatNumber(source.documentCount)}</td>
                    <td>{formatDate(source.lastSyncAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {data.status.reasons.length > 0 && (
        <Callout tone="warning" title="Runtime reasons">
          <ul>
            {data.status.reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </Callout>
      )}
    </div>
  );
}
