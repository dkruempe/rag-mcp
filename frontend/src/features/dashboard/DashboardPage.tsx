import { useState } from "react";
import { Link } from "react-router-dom";
import { fetchDashboard } from "../../api/public";
import { useApi } from "../../hooks/useApi";
import { useProgressStream } from "../../hooks/useProgressStream";
import {
  formatAge,
  formatDate,
  formatDuration,
  formatNumber,
  formatPercent,
  jobTone,
} from "../../utils/format";
import {
  Callout,
  Card,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
} from "../../components/ui";
import { MetricCard } from "../../components/tables/MetricCard";
import { PageHeader } from "../../components/layout/PageHeader";

export function DashboardPage() {
  const dashboard = useApi("dashboard", fetchDashboard);
  const live = useProgressStream();
  const [sourceFilter, setSourceFilter] = useState("");

  if (dashboard.loading && !dashboard.data) {
    return <LoadingState label="Loading the knowledge base overview…" />;
  }
  if (dashboard.error || !dashboard.data) {
    return (
      <ErrorState
        title="Dashboard unavailable"
        action={
          <button type="button" className="button-link" onClick={dashboard.reload}>
            Retry
          </button>
        }
      >
        {dashboard.error ?? "No data was returned."}
      </ErrorState>
    );
  }

  const {
    status,
    stats,
    jobs,
    capturedAt,
    stale,
    adminEnabled,
    backup,
    health,
    retention,
    failedJobs,
    runningJobs,
  } = dashboard.data;
  const progress = live.progress ?? dashboard.data.progress;
  const running = progress?.running ?? false;
  const activeDocuments =
    stats?.sources.reduce((sum, source) => sum + source.documentCount, 0) ?? 0;
  const visibleSources =
    stats?.sources.filter((source) =>
      sourceFilter.trim()
        ? source.name.toLowerCase().includes(sourceFilter.trim().toLowerCase())
        : true,
    ) ?? [];

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Dashboard"
        title="Knowledge base overview"
        lead={
          adminEnabled
            ? "Documents, index freshness and recent ingestion at a glance. Search and reading are read-only; maintenance runs in the admin console."
            : "Documents, index freshness and recent ingestion at a glance. Search and reading are read-only on this instance."
        }
        actions={
          <>
            <Link className="button primary" to="/search">
              Search the knowledge base
            </Link>
            <Link className="button secondary" to="/status">
              System diagnostics
            </Link>
            {adminEnabled && (
              <Link className="button ghost" to="/admin">
                Admin console
              </Link>
            )}
          </>
        }
      />

      <section className="status-banner" aria-label="Runtime status">
        <div>
          <p className="eyebrow">Runtime</p>
          <h2>Knowledge base is {status.status.toLowerCase()}</h2>
          <p className="card-subtitle">{status.nextStep}</p>
        </div>
        <div className="status-facts">
          <StatusBadge status={status.status} />
          {stale && (
            <span className="text-muted">
              Stats {formatAge(capturedAt)} · cached snapshot; the runtime status above is current.
            </span>
          )}
          <span>Checked {formatDate(capturedAt)}</span>
        </div>
      </section>
      {status.reasons.length > 0 && status.status !== "READY" && (
        <Callout
          tone={status.status === "DOWN" ? "danger" : "warning"}
          title={`Runtime is ${status.status.toLowerCase()}`}
        >
          <ul>
            {status.reasons.map((reason) => (
              <li key={reason}>{reason}</li>
            ))}
          </ul>
        </Callout>
      )}

      {(backup || health || retention) && (
        <Card
          title="Operations"
          description="Backup freshness, readiness and the retention plan. Retention only runs when it is explicitly enabled."
        >
          <div className="metric-grid">
            {health && (
              <MetricCard
                label="Readiness"
                value={health.ready ? "Ready" : status.status}
                hint={
                  health.ready ? "Live endpoint answers; store and index agree." : health.nextStep
                }
              />
            )}
            {backup && (
              <MetricCard
                label="Latest backup"
                value={
                  backup.available
                    ? backup.ageDays == null
                      ? "Unknown age"
                      : `${backup.ageDays} days old`
                    : "Missing"
                }
                hint={
                  backup.available
                    ? `${backup.bundles} verified bundle${backup.bundles === 1 ? "" : "s"}${
                        backup.newest ? ` · ${backup.newest}` : ""
                      }`
                    : (backup.problem ?? "No manifest backup bundle.")
                }
              />
            )}
            {retention && (
              <MetricCard
                label="Retention"
                value={retention.blocked ? "Blocked" : retention.dryRun ? "Dry run" : "Enabled"}
                hint={`${formatNumber(retention.queryLogCandidates)} of ${formatNumber(
                  retention.queryLogRows,
                )} log rows and ${formatNumber(retention.rawCandidates)} of ${formatNumber(
                  retention.rawFiles,
                )} raw files would expire.${
                  retention.blocked ? ` Blocked: ${retention.reasons.join(" · ")}` : ""
                }`}
              />
            )}
            <MetricCard
              label="Active jobs"
              value={formatNumber(runningJobs.length)}
              hint={
                failedJobs.length > 0
                  ? `${failedJobs.length} recent failure${failedJobs.length === 1 ? "" : "s"}`
                  : "No recent failures."
              }
            />
          </div>
          {backup?.stale && (
            <Callout tone="warning" title="Backup is older than seven days">
              Run the backup and a verified restore drill before the next corpus change. A bundle
              without a manifest cannot be restored and is not counted.
            </Callout>
          )}
          {failedJobs.length > 0 && (
            <div className="stack-sm">
              <h3>Recent failed jobs</h3>
              <ul>
                {failedJobs.map((job) => (
                  <li key={job.id}>
                    {adminEnabled ? (
                      <Link to={`/admin/jobs/${job.id}`}>
                        <strong>{job.type}</strong>
                      </Link>
                    ) : (
                      <strong>{job.type}</strong>
                    )}{" "}
                    · {formatDate(job.startedAt ?? job.createdAt)} · {job.message ?? job.status}
                  </li>
                ))}
              </ul>
            </div>
          )}
        </Card>
      )}

      {progress && progress.status !== "IDLE" && (
        <Card
          title={running ? "Ingest in progress" : "Last ingest"}
          description={`${progress.phase} · ${
            running
              ? "updates automatically"
              : `last recorded run${progress.source ? ` for ${progress.source}` : ""}`
          }`}
          actions={<StatusBadge status={progress.status} />}
        >
          <div className="stack-sm">
            <div className="cluster">
              <strong>{progress.percent} %</strong>
              <span className="text-muted">
                {formatNumber(progress.processed)} / {formatNumber(progress.total)} {progress.unit}
              </span>
              <span className="text-muted">
                {running ? `ETA ${formatDuration(progress.etaSeconds)}` : "Finished"}
              </span>
            </div>
            <progress className="progress" value={progress.percent} max={100} />
            <p className="metric-hint">{progress.message || "No message."}</p>
            {stats && progress.total > 0 && progress.total !== stats.chunks && (
              <p className="metric-hint">
                This counter belongs to the run, not to the corpus. The corpus has{" "}
                {formatNumber(stats.chunks)} active chunks.
              </p>
            )}
          </div>
        </Card>
      )}

      {stats ? (
        <div className="metric-grid">
          <MetricCard
            label="Documents"
            value={formatNumber(stats.documents)}
            hint={
              activeDocuments > 0 && activeDocuments !== stats.documents
                ? `${formatNumber(activeDocuments)} with active documents`
                : "Stored in Derby"
            }
          />
          <MetricCard
            label="Active chunks"
            value={formatNumber(stats.chunks)}
            hint={`Derby rev ${stats.derbyRev}`}
          />
          <MetricCard
            label="Indexed chunks"
            value={stats.indexedChunks < 0 ? "unknown" : formatNumber(stats.indexedChunks)}
            hint={`Lucene gen ${stats.luceneGen}`}
          />
          <MetricCard
            label="Embedding"
            value={stats.embeddingAvailable ? "enabled" : "keyword fallback"}
            hint={stats.embeddingModel}
          />
          <MetricCard
            label="Queries"
            value={formatNumber(stats.queryCount)}
            hint="Recorded in this home"
          />
        </div>
      ) : (
        <Callout tone="warning" title="Statistics unavailable">
          The document and index counts could not be read. See the logs for details.
        </Callout>
      )}

      {stats && (
        <Card
          title="Quality and operations"
          description={
            live.connected
              ? "Live progress via server-sent events."
              : "Progress falls back to polling when SSE is unavailable."
          }
        >
          <div className="metric-grid">
            <MetricCard
              label="Zero-hit rate"
              value={formatPercent(stats.onlineMetrics?.zeroHitRate, 1)}
              hint="Queries with no result in the query log"
            />
            <MetricCard
              label="Answerable rate"
              value={formatPercent(stats.onlineMetrics?.answerableRate, 1)}
              hint="Recorded verdicts in the query log"
            />
            <MetricCard
              label="p50 search"
              value={
                stats.onlineMetrics?.latencyP50Ms != null
                  ? `${stats.onlineMetrics.latencyP50Ms} ms`
                  : "–"
              }
            />
            <MetricCard
              label="p95 search"
              value={
                stats.onlineMetrics?.latencyP95Ms != null
                  ? `${stats.onlineMetrics.latencyP95Ms} ms`
                  : "–"
              }
            />
            <MetricCard
              label="Failed documents"
              value={formatNumber(stats.failedDocuments)}
              hint="Needs operator attention"
            />
            <MetricCard
              label="Unresolved skips"
              value={formatNumber(stats.unresolvedSkippedItems)}
            />
            <MetricCard
              label="Embedding coverage"
              value={stats.chunks > 0 ? formatPercent(stats.embeddingCoverageRatio, 1) : "–"}
              hint={`${formatNumber(stats.coveredChunks)} chunks embedded`}
            />
          </div>
        </Card>
      )}

      <Card
        title="Recent ingestion runs"
        description={
          adminEnabled
            ? "Newest first. Open the admin jobs page for full detail."
            : "Newest first. Each row is the last recorded result of an ingest job."
        }
        actions={
          adminEnabled ? (
            <Link className="button secondary" to="/admin/jobs">
              All jobs
            </Link>
          ) : undefined
        }
      >
        {jobs.length === 0 ? (
          <EmptyState title="No ingest runs recorded">
            {adminEnabled
              ? "Start an ingest from the admin console when you have configured a source."
              : "No ingest has run yet on this instance."}
          </EmptyState>
        ) : (
          <div className="table-wrap">
            <table className="data-table responsive-table">
              <caption className="visually-hidden">Recent ingestion runs</caption>
              <thead>
                <tr>
                  <th scope="col">Run</th>
                  <th scope="col">Status</th>
                  <th scope="col">Started</th>
                  <th scope="col">Duration</th>
                  <th scope="col">Exit</th>
                </tr>
              </thead>
              <tbody>
                {jobs.map((job) => (
                  <tr key={job.id ?? `${job.startedAt}-${job.status}`}>
                    <td className="mono" data-label="Run">
                      {job.id ?? "–"}
                    </td>
                    <td data-label="Status">
                      <StatusBadge status={job.status} tone={jobTone(job.status)} />
                    </td>
                    <td data-label="Started">{formatDate(job.startedAt)}</td>
                    <td data-label="Duration">{job.duration ?? "–"}</td>
                    <td data-label="Exit">{job.exitCode ?? "–"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      {stats?.sources && stats.sources.length > 0 && (
        <Card
          title="Sources"
          description="Configured ingest sources and document counts. Filter by source name."
          actions={
            <label className="field source-filter">
              <span className="visually-hidden">Filter sources</span>
              <input
                className="control"
                type="search"
                value={sourceFilter}
                placeholder="Filter sources"
                onChange={(event) => setSourceFilter(event.target.value)}
              />
            </label>
          }
        >
          {visibleSources.length === 0 ? (
            <p className="field-hint">No source name matches “{sourceFilter}”.</p>
          ) : (
            <div className="table-wrap">
              <table className="data-table responsive-table">
                <caption className="visually-hidden">Configured sources</caption>
                <thead>
                  <tr>
                    <th scope="col">Name</th>
                    <th scope="col">Kind</th>
                    <th scope="col">Documents</th>
                    <th scope="col">Last sync</th>
                    <th scope="col">Age</th>
                  </tr>
                </thead>
                <tbody>
                  {visibleSources.map((source) => (
                    <tr key={source.id}>
                      <td data-label="Name">{source.name}</td>
                      <td data-label="Kind">{source.kind}</td>
                      <td data-label="Documents">{formatNumber(source.documentCount)}</td>
                      <td data-label="Last sync">{formatDate(source.lastSyncAt)}</td>
                      <td data-label="Age">
                        {source.lastSyncAt ? formatAge(source.lastSyncAt) : "–"}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}
    </div>
  );
}
