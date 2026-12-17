import { useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { cancelJob, fetchJob, fetchJobHistory, retryJob } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { usePolling } from "../../hooks/usePolling";
import { formatDate, formatDuration, jobTone } from "../../utils/format";
import {
  Button,
  Callout,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { Pagination } from "../../components/navigation/Pagination";
import { PageHeader } from "../../components/layout/PageHeader";

const PAGE_SIZE = 25;

export function AdminJobsPage() {
  const [type, setType] = useState("");
  const [status, setStatus] = useState("");
  const [filter, setFilter] = useState("");
  const [offset, setOffset] = useState(0);
  const history = useApi(`admin:jobs-history:${type}:${status}:${offset}`, (signal) =>
    fetchJobHistory({ limit: PAGE_SIZE, offset, status, type }, signal),
  );
  const running =
    history.data?.items.some(
      (job) => job.status === "running" || job.status === "queued" || job.status === "started",
    ) ?? false;
  usePolling(running, history.reload);
  const items = history.data?.items ?? [];
  const types = history.data?.types ?? [];
  const statuses = history.data?.statuses ?? [];

  const term = filter.trim().toLowerCase();
  const visible = items.filter((job) =>
    term
      ? `${job.id} ${job.message ?? ""} ${job.type} ${job.detail ?? ""}`
          .toLowerCase()
          .includes(term)
      : true,
  );

  function changeType(next: string) {
    setType(next);
    setOffset(0);
  }

  function changeStatus(next: string) {
    setStatus(next);
    setOffset(0);
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Jobs"
        lead="Start, observe and retry ingestion, index, backup and evaluation jobs."
        actions={
          <Link className="button secondary" to="/admin">
            Back to overview
          </Link>
        }
      />
      {history.loading && !history.data && <LoadingState label="Loading jobs…" />}
      {history.error && !history.data && (
        <ErrorState
          title="Jobs unavailable"
          action={<Button onClick={history.reload}>Retry</Button>}
        >
          {history.error}
        </ErrorState>
      )}
      {history.error && history.data && (
        <Callout tone="warning" title="Job list could not be refreshed">
          <p role="alert">{history.error}</p>
          <p>Showing the last loaded page.</p>
          <Button onClick={history.reload}>Retry</Button>
        </Callout>
      )}
      <Callout tone="info" title="Unified job history">
        Admin jobs and Spring Batch ingestion runs are merged into one newest-first list. Only admin
        jobs can be opened, retried or cancelled from here.
      </Callout>
      {history.data && history.data.total === 0 && (
        <EmptyState title="No jobs yet">Start a job from the admin overview.</EmptyState>
      )}
      {history.data && history.data.total > 0 && (
        <div className="filter-toolbar" role="group" aria-label="Job filters">
          <label className="field">
            <span className="field-label">Type</span>
            <select
              className="control"
              value={type}
              onChange={(event) => changeType(event.target.value)}
            >
              <option value="">Any type</option>
              {types.map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">Status</span>
            <select
              className="control"
              value={status}
              onChange={(event) => changeStatus(event.target.value)}
            >
              <option value="">Any status</option>
              {statuses.map((value) => (
                <option key={value} value={value}>
                  {value}
                </option>
              ))}
            </select>
          </label>
          <label className="field">
            <span className="field-label">Filter this page</span>
            <input
              className="control"
              type="search"
              value={filter}
              placeholder="ID, message or type"
              onChange={(event) => setFilter(event.target.value)}
            />
          </label>
          <p className="field-hint">
            {visible.length} of {items.length} on this page · {history.data.total} total
          </p>
        </div>
      )}
      {visible.length === 0 && history.data && history.data.total > 0 && (
        <EmptyState title="No job on this page matches the filter">
          The type and status filters apply to the whole history; the text filter only narrows the
          current page. Clear the page filter or move to another page.
        </EmptyState>
      )}
      {visible.length > 0 && history.data && (
        <div className="table-wrap">
          <table className="data-table responsive-table">
            <caption className="visually-hidden">Unified job history</caption>
            <thead>
              <tr>
                <th scope="col">Source</th>
                <th scope="col">Type</th>
                <th scope="col">Status</th>
                <th scope="col">Progress</th>
                <th scope="col">Started</th>
                <th scope="col">Message</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((job) => (
                <tr key={job.id}>
                  <td data-label="Source">
                    <span className="cell-sub mono">{job.source}</span>
                  </td>
                  <td data-label="Type">
                    {job.source === "admin" ? (
                      <Link to={`/admin/jobs/${job.id}`}>{job.type}</Link>
                    ) : (
                      <span>{job.type}</span>
                    )}
                    <span className="cell-sub mono">{job.id}</span>
                  </td>
                  <td data-label="Status">
                    <StatusBadge status={job.status.toUpperCase()} tone={jobTone(job.status)} />
                  </td>
                  <td data-label="Progress">
                    {job.total > 0
                      ? `${job.processed}/${job.total} (${job.percent}%)`
                      : job.percent > 0 && job.percent < 100
                        ? `${job.percent}%`
                        : "–"}
                  </td>
                  <td data-label="Started">{formatDate(job.startedAt ?? job.createdAt)}</td>
                  <td data-label="Message">{job.message ?? job.detail ?? "–"}</td>
                  <td data-label="Action">
                    {job.source === "admin" ? (
                      <Link className="button-link" to={`/admin/jobs/${job.id}`}>
                        Details
                      </Link>
                    ) : (
                      <span className="field-hint">Batch metadata</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {history.data && history.data.total > PAGE_SIZE && (
        <Pagination
          page={Math.floor(offset / PAGE_SIZE) + 1}
          pageSize={PAGE_SIZE}
          total={history.data.total}
          unit="jobs"
          onPage={(page) => setOffset((page - 1) * PAGE_SIZE)}
        />
      )}
    </div>
  );
}

export function AdminJobPage() {
  const { jobId = "" } = useParams();
  const job = useApi(`admin:job:${jobId}`, (signal) => fetchJob(jobId, signal));
  const { showToast } = useToast();
  const navigate = useNavigate();
  usePolling(job.data?.running ?? false, job.reload);

  if (job.loading && !job.data) {
    return <LoadingState label="Loading job…" />;
  }
  if (!job.data) {
    return (
      <ErrorState
        title="Job unavailable"
        action={
          <Link className="button secondary" to="/admin/jobs">
            Back to jobs
          </Link>
        }
      >
        {job.error ?? "The job was not found."}
      </ErrorState>
    );
  }
  const data = job.data;

  async function cancel() {
    try {
      await cancelJob(data.id);
      showToast("Cancel requested.", "success");
      job.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Cancel failed.", "danger");
    }
  }

  async function retry() {
    try {
      const next = await retryJob(data.id);
      showToast("Job restarted.", "success");
      job.reload();
      if (next?.id) {
        void navigate(`/admin/jobs/${next.id}`);
      }
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Retry failed.", "danger");
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow={`Job ${data.id}`}
        title={data.type}
        lead={`Started by ${data.createdBy}`}
        actions={
          <Link className="button secondary" to="/admin/jobs">
            All jobs
          </Link>
        }
      />
      {job.error && (
        <Callout tone="warning" title="Status could not be refreshed">
          <p role="alert">{job.error}</p>
          <p>Showing the last loaded status.</p>
          <Button onClick={job.reload}>Retry</Button>
        </Callout>
      )}
      <section className="card" aria-busy={job.loading}>
        <div className="card-header">
          <div>
            <h2>Status</h2>
            <p className="card-subtitle">
              {data.running ? "Polling every two seconds" : "Finished"}
            </p>
          </div>
          <StatusBadge status={data.status} tone={jobTone(data.status)} />
        </div>
        <div className="metric-grid">
          <div className="metric-card">
            <p className="metric-label">Created</p>
            <p className="metric-value">{formatDate(data.createdAt)}</p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Started</p>
            <p className="metric-value">{formatDate(data.startedAt)}</p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Finished</p>
            <p className="metric-value">{formatDate(data.finishedAt)}</p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Progress</p>
            <p className="metric-value">{data.percent} %</p>
            <p className="metric-hint">
              {data.processed} / {data.total} {data.unit}
            </p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Rate</p>
            <p className="metric-value">
              {data.ratePerSecond > 0 ? `${data.ratePerSecond.toFixed(1)}/s` : "–"}
            </p>
          </div>
          <div className="metric-card">
            <p className="metric-label">ETA</p>
            <p className="metric-value">{formatDuration(data.etaSeconds)}</p>
          </div>
        </div>
        <progress className="progress" value={data.percent} max={100} />
        <p className="metric-hint">{data.message}</p>
        {data.detail && <pre className="admin-detail">{data.detail}</pre>}
        <div className="form-actions">
          {data.running ? (
            <Button variant="danger" onClick={() => void cancel()}>
              Cancel job
            </Button>
          ) : (
            <Button onClick={() => void retry()}>Run again</Button>
          )}
          {data.type === "EVAL" && data.status === "COMPLETED" && (
            <Link className="button secondary" to={`/admin/evals?run=admin-${data.id}`}>
              Open eval report
            </Link>
          )}
        </div>
      </section>
      <details className="card">
        <summary>Stored job parameters</summary>
        <pre className="admin-detail">{data.paramsJson}</pre>
      </details>
      {data.status === "FAILED" && (
        <Callout tone="danger" title="Job failed">
          Read the message above, fix the cause, then run the job again. If the problem is not
          visible here, open <Link to="/status">System diagnostics</Link>; operators can inspect the
          server log. Do not restart serve while an index or embedding step is still active.
        </Callout>
      )}
    </div>
  );
}
