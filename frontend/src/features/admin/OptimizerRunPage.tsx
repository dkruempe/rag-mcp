import { useParams } from "react-router-dom";
import { useState } from "react";
import { applyOptimizerCandidate, discardOptimizerRun, fetchOptimizerRun } from "../../api/admin";
import type { OptimizerCandidate, OptimizerCandidateMetrics } from "../../types/api";
import { useApi } from "../../hooks/useApi";
import { usePolling } from "../../hooks/usePolling";
import { formatNumber, formatPercent } from "../../utils/format";
import {
  Button,
  Callout,
  Card,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { ConfirmDialog } from "../../components/feedback/ConfirmDialog";
import { PageHeader } from "../../components/layout/PageHeader";
import { MetricCard } from "../../components/tables/MetricCard";

export function OptimizerRunPage() {
  const { runId = "" } = useParams();
  const run = useApi(`admin:optimizer-run:${runId}`, (signal) => fetchOptimizerRun(runId, signal));
  const [applyId, setApplyId] = useState<number | null>(null);
  const [discard, setDiscard] = useState(false);
  const [busy, setBusy] = useState(false);
  const { showToast } = useToast();
  usePolling(run.data?.run.status === "RUNNING", run.reload);

  if (run.loading && !run.data) {
    return <LoadingState label="Loading optimizer run…" />;
  }
  if (run.error || !run.data) {
    return <ErrorState title="Optimizer run unavailable">{run.error}</ErrorState>;
  }
  const { run: record, candidates } = run.data;
  const baseline = metrics(record.baselineJson);
  const recommended =
    candidates.find((candidate) => candidate.id === record.recommendationCandidateId) ?? null;

  async function apply() {
    if (applyId == null) {
      return;
    }
    setBusy(true);
    try {
      await applyOptimizerCandidate(record.id, applyId, record.baselineRankingRev);
      showToast("Ranking profile applied.", "success");
      setApplyId(null);
      run.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Apply failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  async function discardRun() {
    setBusy(true);
    try {
      await discardOptimizerRun(record.id);
      showToast("Run discarded.", "success");
      setDiscard(false);
      run.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Discard failed.", "danger");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin · Quality"
        title={`Optimizer run ${record.id}`}
        lead={`${record.product} · ${record.evalFile} · ${record.status}`}
        actions={<Button onClick={run.reload}>Refresh</Button>}
      />
      <section className="status-banner">
        <div>
          <p className="eyebrow">Run</p>
          <h2>{record.status}</h2>
          <p className="card-subtitle">
            Basis-Rev {record.baselineRankingRev} · Policy {record.policyJson.length} bytes
          </p>
        </div>
        <div className="status-facts">
          <StatusBadge status={record.status} />
          {record.appliedAt && <StatusBadge status="APPLIED" tone="success" />}
          {record.discardedAt && <StatusBadge status="DISCARDED" tone="neutral" />}
        </div>
      </section>

      {record.status === "RUNNING" && (
        <Callout tone="info" title="Optimization running">
          Candidates are evaluated sequentially; this can take a few minutes.
        </Callout>
      )}
      {record.status === "FAILED" && (
        <Callout tone="danger" title="Run failed">
          Check the job detail and server log for the cause.
        </Callout>
      )}

      {recommended ? (
        <Card
          title="Recommendation"
          description="Only feasible candidates are recommended. Apply remains a manual action."
          actions={
            !record.appliedAt && !record.discardedAt ? (
              <Button variant="primary" onClick={() => setApplyId(recommended.id)}>
                Apply profile
              </Button>
            ) : undefined
          }
        >
          <div className="metric-grid">
            <MetricCard label="Recall" value={formatPercent(metric(recommended, "recallAtK"))} />
            <MetricCard label="MRR" value={formatPercent(metric(recommended, "mrrAtK"))} />
            <MetricCard
              label="Strict MRR"
              value={formatPercent(metric(recommended, "strictMrrAtK"))}
            />
            <MetricCard
              label="p95"
              value={`${formatNumber(metric(recommended, "p95LatencyMs"))} ms`}
            />
            <MetricCard label="Score" value={formatPercent(recommended.score)} />
          </div>
          <details>
            <summary>Profile delta</summary>
            <pre className="admin-detail">{recommended.profileJson}</pre>
          </details>
        </Card>
      ) : (
        <Callout tone="warning" title="No feasible recommendation">
          All candidates violated at least one policy bound. Nothing will be applied.
        </Callout>
      )}

      {baseline && candidates.some((candidate) => metrics(candidate.metricsJson)) && (
        <Card
          title="Quality vs. latency"
          description="MRR (higher is better) against p95 (lower is better)."
        >
          <Scatter candidates={candidates} baseline={baseline} recommendedId={recommended?.id} />
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">Candidate metrics</caption>
              <thead>
                <tr>
                  <th scope="col">Stage</th>
                  <th scope="col">Recall</th>
                  <th scope="col">MRR</th>
                  <th scope="col">p95</th>
                  <th scope="col">Feasible</th>
                  <th scope="col">Score</th>
                </tr>
              </thead>
              <tbody>
                {candidates.map((candidate) => {
                  const m = metrics(candidate.metricsJson);
                  return (
                    <tr key={candidate.id}>
                      <td>{candidate.stage}</td>
                      <td>{formatPercent(m?.recallAtK)}</td>
                      <td>{formatPercent(m?.mrrAtK)}</td>
                      <td>{m?.p95LatencyMs != null ? `${m.p95LatencyMs} ms` : "–"}</td>
                      <td>{candidate.feasible ? "yes" : "no"}</td>
                      <td>{formatPercent(candidate.score)}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </Card>
      )}

      <Card title="Candidates" description="Every persisted stage, including rejected candidates.">
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">Optimizer candidates</caption>
            <thead>
              <tr>
                <th scope="col">#</th>
                <th scope="col">Stage</th>
                <th scope="col">Score</th>
                <th scope="col">Feasible</th>
                <th scope="col">Note</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {candidates.map((candidate) => (
                <tr key={candidate.id}>
                  <td>{candidate.seq}</td>
                  <td>{candidate.stage}</td>
                  <td>{formatPercent(candidate.score)}</td>
                  <td>{candidate.feasible ? "yes" : "no"}</td>
                  <td>{candidate.note ?? "–"}</td>
                  <td>
                    {candidate.id === record.recommendationCandidateId &&
                    !record.appliedAt &&
                    !record.discardedAt ? (
                      <button
                        className="button-link"
                        type="button"
                        onClick={() => setApplyId(candidate.id)}
                      >
                        Apply
                      </button>
                    ) : (
                      "–"
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {!record.appliedAt && !record.discardedAt && record.status !== "RUNNING" && (
          <div className="form-actions">
            <Button variant="danger" onClick={() => setDiscard(true)}>
              Discard run
            </Button>
          </div>
        )}
      </Card>

      <Card title="Policy snapshot" description="The exact policy used for this run.">
        <pre className="admin-detail">{record.policyJson}</pre>
      </Card>

      <ConfirmDialog
        open={applyId !== null}
        title="Apply ranking profile?"
        description="The recommended profile becomes the active DB override for this product."
        confirmLabel="Apply"
        busy={busy}
        onConfirm={() => void apply()}
        onDismiss={() => setApplyId(null)}
      />
      <ConfirmDialog
        open={discard}
        title="Discard optimizer run?"
        description="The run stays in history but cannot be applied afterwards."
        confirmLabel="Discard"
        danger
        busy={busy}
        onConfirm={() => void discardRun()}
        onDismiss={() => setDiscard(false)}
      />
    </div>
  );
}

function metrics(value: string | null | undefined): OptimizerCandidateMetrics | null {
  if (!value) {
    return null;
  }
  try {
    return JSON.parse(value) as OptimizerCandidateMetrics;
  } catch {
    return null;
  }
}

function metric(candidate: OptimizerCandidate, key: keyof OptimizerCandidateMetrics): number {
  const value = metrics(candidate.metricsJson)?.[key];
  return typeof value === "number" ? value : 0;
}

function Scatter({
  candidates,
  baseline,
  recommendedId,
}: {
  candidates: OptimizerCandidate[];
  baseline: OptimizerCandidateMetrics;
  recommendedId?: number;
}) {
  const points = candidates
    .map((candidate) => ({ candidate, metrics: metrics(candidate.metricsJson) }))
    .filter(
      (item): item is { candidate: OptimizerCandidate; metrics: OptimizerCandidateMetrics } =>
        item.metrics?.p95LatencyMs != null && item.metrics?.mrrAtK != null,
    );
  if (points.length === 0) {
    return <p className="field-hint">No chartable candidate metrics yet.</p>;
  }
  const all = [
    ...points.map((point) => ({
      x: point.metrics.p95LatencyMs ?? 0,
      y: point.metrics.mrrAtK ?? 0,
    })),
    { x: baseline.p95LatencyMs ?? 0, y: baseline.mrrAtK ?? 0 },
  ];
  const maxX = Math.max(...all.map((point) => point.x), 1);
  const minY = Math.min(...all.map((point) => point.y), 0);
  const maxY = Math.max(...all.map((point) => point.y), 1);
  const px = (x: number) => 40 + (x / maxX) * 560;
  const py = (y: number) => 220 - ((y - minY) / Math.max(0.0001, maxY - minY)) * 180;
  return (
    <svg
      viewBox="0 0 640 260"
      role="img"
      aria-label="Candidate MRR against p95 latency"
      className="optimizer-chart"
    >
      <line x1="40" y1="220" x2="600" y2="220" stroke="currentColor" opacity="0.35" />
      <line x1="40" y1="40" x2="40" y2="220" stroke="currentColor" opacity="0.35" />
      <circle
        cx={px(baseline.p95LatencyMs ?? 0)}
        cy={py(baseline.mrrAtK ?? 0)}
        r="5"
        fill="var(--color-info)"
      />
      {points.map((point) => (
        <circle
          key={point.candidate.id}
          cx={px(point.metrics.p95LatencyMs ?? 0)}
          cy={py(point.metrics.mrrAtK ?? 0)}
          r={point.candidate.id === recommendedId ? 7 : 4}
          fill={point.candidate.feasible ? "var(--color-success)" : "var(--color-danger)"}
          opacity={point.candidate.id === recommendedId ? 1 : 0.7}
        />
      ))}
      <text x="320" y="252" textAnchor="middle" fontSize="11">
        p95 latency (ms)
      </text>
      <text x="14" y="130" textAnchor="middle" fontSize="11" transform="rotate(-90 14 130)">
        MRR
      </text>
    </svg>
  );
}
