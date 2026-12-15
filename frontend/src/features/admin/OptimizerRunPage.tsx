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
  usePolling(run.data?.run.status === "RUNNING" || run.data?.run.status === "QUEUED", run.reload);

  if (run.loading && !run.data) {
    return <LoadingState label="Loading optimizer run…" />;
  }
  if (run.error || !run.data) {
    return <ErrorState title="Optimizer run unavailable">{run.error}</ErrorState>;
  }
  const { run: record, candidates, coverage, exploratory, failureMessage } = run.data;
  const baselineCandidate = candidates.find((candidate) => candidate.stage === "BASELINE");
  const baseline = metrics(baselineCandidate?.metricsJson ?? record.baselineJson);
  const baselineMetrics = baselineCandidate ? metrics(baselineCandidate.metricsJson) : null;
  const sampleSize = baselineMetrics?.totalQuestions;
  const sampleLabel = sampleSize
    ? `the fixed ${sampleSize}-question latency sample`
    : "the fixed latency sample";
  const recommended =
    candidates.find((candidate) => candidate.id === record.recommendationCandidateId) ?? null;
  const chartCandidates = candidates.filter((candidate) => candidate.stage === "SCREEN");
  const recommendedScreen = chartCandidates.find(
    (candidate) => candidate.profileJson === recommended?.profileJson,
  );
  const baselineScore = baselineCandidate?.score ?? null;
  const minScoreGain = policyMinScoreGain(record.policyJson);
  const bestFeasible =
    candidates
      .filter((candidate) => candidate.stage === "VALIDATE" && candidate.feasible)
      .sort((left, right) => right.score - left.score)[0] ?? null;
  const gateRejected = candidates
    .filter((candidate) => candidate.stage === "VALIDATE" && !candidate.feasible)
    .slice(0, 3);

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
          {coverage && (
            <p className="card-subtitle">
              Tune {coverage.tune} · Validate {coverage.validate}
              {exploratory ? " · Exploratory" : ""}
            </p>
          )}
        </div>
        <div className="status-facts">
          <StatusBadge status={record.status} />
          {record.appliedAt && <StatusBadge status="APPLIED" tone="success" />}
          {record.discardedAt && <StatusBadge status="DISCARDED" tone="neutral" />}
        </div>
      </section>

      {record.status === "QUEUED" && (
        <Callout tone="info" title="Baseline evaluation queued">
          The baseline is evaluated before candidates; this can take a minute.
        </Callout>
      )}
      {record.status === "RUNNING" && (
        <Callout tone="info" title="Optimization running">
          Candidates are evaluated sequentially; this can take a few minutes.
        </Callout>
      )}
      {exploratory && (
        <Callout tone="info" title="Exploratory run">
          Fewer than the policy's exploratory threshold of questions per split. A recommendation is
          still manual; no profile is applied automatically.
        </Callout>
      )}

      {record.status === "FAILED" ? (
        <Callout tone="danger" title="Run failed" live>
          {failureMessage ?? "The job failed. Open the job detail for the complete message."}
        </Callout>
      ) : recommended ? (
        <Card
          title="Recommendation"
          description={
            exploratory
              ? "Only feasible candidates are recommended. Apply remains a manual action. Exploratory run: fewer than the policy's exploratory threshold of questions per split; no profile is applied automatically."
              : "Only feasible candidates are recommended. Apply remains a manual action."
          }
          actions={
            !record.appliedAt && !record.discardedAt ? (
              <Button variant="primary" onClick={() => setApplyId(recommended.id)}>
                Apply profile
              </Button>
            ) : undefined
          }
        >
          <div className="metric-grid">
            <MetricCard
              label="Holdout recall"
              value={formatPercent(metric(recommended, "recallAtK"))}
            />
            <MetricCard label="Holdout MRR" value={formatPercent(metric(recommended, "mrrAtK"))} />
            <MetricCard
              label="Holdout strict MRR"
              value={formatPercent(metric(recommended, "strictMrrAtK"))}
            />
            <MetricCard
              label="Holdout p95"
              value={`${formatNumber(metric(recommended, "p95LatencyMs"))} ms`}
            />
            <MetricCard label="Score (full tune)" value={formatPercent(recommended.score)} />
          </div>
          <details>
            <summary>Profile delta</summary>
            <pre className="admin-detail">{recommended.profileJson}</pre>
          </details>
        </Card>
      ) : record.status === "COMPLETED" ? (
        <Callout tone="warning" title="No feasible recommendation">
          <p>No candidate met the policy gates and the minimum score gain. Nothing was applied.</p>
          {bestFeasible && baselineScore != null && (
            <p>
              Best feasible finalist: {formatPercent(bestFeasible.score)}; required:{" "}
              {formatPercent(baselineScore + minScoreGain)} (baseline {formatPercent(baselineScore)}{" "}
              + gain {formatPercent(minScoreGain)}).
            </p>
          )}
          {gateRejected.length > 0 && (
            <ul>
              {gateRejected.map((candidate) => (
                <li key={candidate.id}>{candidate.note ?? "No note recorded."}</li>
              ))}
            </ul>
          )}
        </Callout>
      ) : null}

      {baseline && chartCandidates.some((candidate) => metrics(candidate.metricsJson)) && (
        <Card
          title="Quality vs. latency"
          description={`Screen candidates on ${sampleLabel}; the recommendation is validated on the holdout and shown above.`}
        >
          <Scatter
            candidates={chartCandidates}
            baseline={baseline}
            recommendedId={recommendedScreen?.id}
          />
          <div className="table-wrap">
            <table className="data-table responsive-table">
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
                      <td data-label="Stage">{candidate.stage}</td>
                      <td data-label="Recall">{formatPercent(m?.recallAtK)}</td>
                      <td data-label="MRR">{formatPercent(m?.mrrAtK)}</td>
                      <td data-label="p95">
                        {m?.p95LatencyMs != null ? `${m.p95LatencyMs} ms` : "–"}
                      </td>
                      <td data-label="Feasible">{candidate.feasible ? "yes" : "no"}</td>
                      <td data-label="Score">{formatPercent(candidate.score)}</td>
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
          <table className="data-table responsive-table">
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
                  <td data-label="#">{candidate.seq}</td>
                  <td data-label="Stage">{candidate.stage}</td>
                  <td data-label="Score">{formatPercent(candidate.score)}</td>
                  <td data-label="Feasible">{candidate.feasible ? "yes" : "no"}</td>
                  <td data-label="Note">{candidate.note ?? "–"}</td>
                  <td data-label="Action">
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

/**
 * Reads the policy's minimum score gain from its JSON. Parsing failures fall
 * back to 0 so a malformed snapshot never hides the callout; a present
 * `quality` object without the field uses the backend default of 0.005.
 */
function policyMinScoreGain(value: string | null | undefined): number {
  if (!value) {
    return 0;
  }
  let parsed: unknown;
  try {
    parsed = JSON.parse(value);
  } catch {
    return 0;
  }
  if (typeof parsed !== "object" || parsed === null || !("quality" in parsed)) {
    return 0;
  }
  const quality = (parsed as { quality?: unknown }).quality;
  if (typeof quality !== "object" || quality === null) {
    return 0;
  }
  const gain = (quality as { minScoreGain?: unknown }).minScoreGain;
  return typeof gain === "number" ? gain : 0.005;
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
