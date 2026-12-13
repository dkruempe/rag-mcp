import { useMemo, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { cancelJob, fetchJob, fetchJobs, retryJob } from "../../api/admin";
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
import { PageHeader } from "../../components/layout/PageHeader";

export function AdminJobsPage() {
  const jobs = useApi("admin:jobs", fetchJobs);
  const running = jobs.data?.some((job) => job.running) ?? false;
  usePolling(running, jobs.reload);
  const [type, setType] = useState("");
  const [status, setStatus] = useState("");
  const [filter, setFilter] = useState("");

  const types = useMemo(
    () => Array.from(new Set((jobs.data ?? []).map((job) => job.type))).sort(),
    [jobs.data],
  );
  const statuses = useMemo(
    () => Array.from(new Set((jobs.data ?? []).map((job) => job.status))).sort(),
    [jobs.data],
  );
  const visible = (jobs.data ?? []).filter((job) => {
    if (type && job.type !== type) {
      return false;
    }
    if (status && job.status !== status) {
      return false;
    }
    const term = filter.trim().toLowerCase();
    return term
      ? `${job.id} ${job.message} ${job.type}`.toLowerCase().includes(term)
      : true;
  });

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
      {jobs.loading && !jobs.data && <LoadingState label="Loading jobs…" />}
      {jobs.error && (
        <ErrorState title="Jobs unavailable" action={<Button onClick={jobs.reload}>Retry</Button>}>
          {jobs.error}
        </ErrorState>
      )}
      {jobs.data && jobs.data.length === 0 && (
        <EmptyState title="No admin jobs yet">Start one from the admin overview.</EmptyState>
      )}
      <Callout tone="info" title="Two job histories">
        This page lists jobs started from the admin console and the optimizer. Ingestion runs
        recorded by the batch pipeline appear on the <Link to="/">dashboard</Link>; a unified list is
        not implemented yet.
      </Callout>
      {jobs.data && jobs.data.length > 0 && (
        <div className="filter-toolbar" aria-label="Job filters">
          <label className="field">
            <span className="field-label">Type</span>
            <select className="control" value={type} onChange={(event) => setType(event.target.value)}>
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
              onChange={(event) => setStatus(event.target.value)}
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
            <span className="field-label">Filter</span>
            <input
              className="control"
              type="search"
              value={filter}
              placeholder="ID, message or type"
              onChange={(event) => setFilter(event.target.value)}
            />
          </label>
          <p className="field-hint">
            {visible.length} of {jobs.data.length} jobs
          </p>
        </div>
      )}
      {jobs.data && jobs.data.length > 0 && visible.length === 0 && (
        <EmptyState title="No job matches these filters">Clear the filters to see all jobs.</EmptyState>
      )}
      {visible.length > 0 && (
        <div className="table-wrap">
          <table className="data-table responsive-table">
            <caption className="visually-hidden">Admin jobs</caption>
            <thead>
              <tr>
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
                  <td data-label="Type">
                    <Link to={`/admin/jobs/${job.id}`}>{job.type}</Link>
                    <span className="cell-sub mono">{job.id}</span>
                  </td>
                  <td data-label="Status">
                    <StatusBadge status={job.status} tone={jobTone(job.status)} />
                  </td>
                  <td data-label="Progress">
                    {job.total > 0 ? `${job.processed}/${job.total} (${job.percent}%)` : "–"}
                  </td>
                  <td data-label="Started">{formatDate(job.startedAt)}</td>
                  <td data-label="Message">{job.message}</td>
                  <td data-label="Action">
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
  if (job.error || !job.data) {
    return (
      <ErrorState
        title="Job unavailable"
        action={
          <Link className="button secondary" to="/admin/jobs">
            Back to jobs
          </Link>
        }
      >
        {job.error}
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
      <section className="card">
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
