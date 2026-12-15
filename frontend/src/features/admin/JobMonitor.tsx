import { fetchJob } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { usePolling } from "../../hooks/usePolling";
import { formatDuration, jobTone } from "../../utils/format";
import { StatusBadge } from "../../components/ui";

export function JobMonitor({ jobId }: { jobId: string }) {
  const job = useApi(`admin:job:${jobId}`, (signal) => fetchJob(jobId, signal));
  usePolling(job.data?.running ?? false, job.reload);

  if (job.error) {
    return <p className="field-error">{job.error}</p>;
  }
  if (!job.data) {
    return <p className="field-hint">Loading job…</p>;
  }
  return (
    <div className="stack-sm">
      <div className="cluster">
        <StatusBadge status={job.data.status} tone={jobTone(job.data.status)} />
        <span className="text-muted">{job.data.message}</span>
      </div>
      <progress className="progress" value={job.data.percent} max={100} />
      <p className="metric-hint">
        {job.data.processed} / {job.data.total} {job.data.unit} · ETA{" "}
        {formatDuration(job.data.etaSeconds)}
      </p>
      {job.data.detail && <pre className="admin-detail">{job.data.detail}</pre>}
    </div>
  );
}
