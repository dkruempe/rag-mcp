import { useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import {
  deleteEvalSet,
  fetchEvalReport,
  fetchEvalSets,
  fetchEvals,
  saveEvalSet,
} from "../../api/admin";
import type { EvalReport, EvalRun, EvalSet } from "../../types/api";
import { useApi } from "../../hooks/useApi";
import { formatDate, formatNumber, formatPercent } from "../../utils/format";
import {
  Button,
  Callout,
  Dialog,
  EmptyState,
  ErrorState,
  LoadingState,
  StatusBadge,
  TextField,
  useToast,
} from "../../components/ui";
import { TextAreaField } from "../../components/forms/Controls";
import { PageHeader } from "../../components/layout/PageHeader";
import { ConfirmDialog } from "../../components/feedback/ConfirmDialog";
import { JobLauncher } from "./JobLauncher";
import { EvalSetEditor } from "./EvalSetEditor";

const GATES = [
  { label: "Recall@K ≥ 90 %", value: (report: EvalReport) => report.recallAtK ?? 0, target: 0.9 },
  { label: "MRR@K ≥ 70 %", value: (report: EvalReport) => report.mrrAtK ?? 0, target: 0.7 },
  {
    label: "Strict Recall ≥ 85 %",
    value: (report: EvalReport) => report.strictRecallAtK ?? 0,
    target: 0.85,
  },
  {
    label: "Strict MRR ≥ 65 %",
    value: (report: EvalReport) => report.strictMrrAtK ?? 0,
    target: 0.65,
  },
  {
    label: "Citation resolvable ≥ 95 %",
    value: (report: EvalReport) =>
      report.citationChecked ? (report.citationResolvable ?? 0) / report.citationChecked : 0,
    target: 0.95,
  },
  {
    label: "Term match ≥ 80 %",
    value: (report: EvalReport) =>
      report.termChecked ? (report.termMatched ?? 0) / report.termChecked : 0,
    target: 0.8,
  },
  {
    label: "p95 latency ≤ 1000 ms",
    value: (report: EvalReport) => report.p95LatencyMs ?? 0,
    target: 1000,
    inverse: true,
  },
];

function runName(run: EvalRun): string {
  return run.name;
}

export function AdminEvalsPage() {
  const [searchParams] = useSearchParams();
  const evals = useApi("admin:evals", fetchEvals);
  const sets = useApi("admin:eval-sets", fetchEvalSets);
  const [selected, setSelected] = useState<string[]>([]);
  const [reportName, setReportName] = useState<string | null>(searchParams.get("run"));
  const [deleteName, setDeleteName] = useState<string | null>(null);
  const [launcher, setLauncher] = useState<{ file?: string; key: number }>({ key: 0 });
  const [deleting, setDeleting] = useState(false);
  const [compareOpen, setCompareOpen] = useState(false);
  const [editing, setEditing] = useState<EvalSet | null>(null);
  const [renameFrom, setRenameFrom] = useState<string | null>(null);
  const [editorError, setEditorError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const { showToast } = useToast();

  async function removeSet() {
    if (!deleteName) {
      return;
    }
    setDeleting(true);
    try {
      await deleteEvalSet(deleteName);
      showToast("Eval set deleted.", "success");
      setDeleteName(null);
      sets.reload();
      evals.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Delete failed.", "danger");
    } finally {
      setDeleting(false);
    }
  }

  async function saveSet() {
    if (!editing) {
      return;
    }
    setSaving(true);
    setEditorError(null);
    try {
      await saveEvalSet(editing.name, editing.content);
      if (renameFrom && renameFrom !== editing.name) {
        // Renaming creates the new file; drop the old one afterwards so the
        // lab does not show two copies. A missing old file is not an error.
        await deleteEvalSet(renameFrom).catch(() => undefined);
      }
      showToast("Eval set saved and validated.", "success");
      setEditing(null);
      setRenameFrom(null);
      sets.reload();
      evals.reload();
    } catch (cause) {
      setEditorError(cause instanceof Error ? cause.message : "Save failed.");
    } finally {
      setSaving(false);
    }
  }

  function selectSet(file: string) {
    setLauncher((current) => ({ file, key: current.key + 1 }));
    document
      .getElementById("eval-launcher")
      ?.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  function newEvalSet() {
    setRenameFrom(null);
    setEditing({
      name: "new-set.yaml",
      content:
        'version: 1\nquestions:\n  - id: example\n    question: "Example question?"\n    category: en-natural\n    source: example\n    product: example\n    external_id: example.html\n',
    });
  }

  function toggle(name: string) {
    setSelected((current) =>
      current.includes(name)
        ? current.filter((item) => item !== name)
        : [...current, name].slice(-2),
    );
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin · Quality"
        title="Evaluation Lab"
        lead="Run existing eval sets, inspect metrics and compare reports. The frontend never re-implements the retrieval or evaluation engine."
        actions={
          <>
            <Link className="button secondary" to="/admin/settings">
              Ranking settings
            </Link>
            <Button onClick={newEvalSet}>New eval set</Button>
          </>
        }
      />
      {evals.loading && !evals.data && <LoadingState label="Loading evaluation data…" />}
      {evals.error && (
        <ErrorState
          title="Evaluation data unavailable"
          action={<Button onClick={evals.reload}>Retry</Button>}
        >
          {evals.error}
        </ErrorState>
      )}
      {evals.data && (
        <>
          <div id="eval-launcher">
            <JobLauncher
              key={launcher.key}
              sources={[]}
              evalFiles={evals.data.files.filter((file) => file.runnable).map((file) => file.name)}
              initialType="EVAL"
              initialFile={launcher.file}
            />
          </div>
          <section className="card">
            <div className="card-header">
              <div>
                <h2>Coverage by product</h2>
                <p className="card-subtitle">
                  Eval questions grouped by product. Products without a set are the gaps to close
                  before tuning their ranking.
                </p>
              </div>
            </div>
            {evals.data.products.length === 0 ? (
              <EmptyState title="No products or eval files found">
                Add a YAML question set under KB_HOME/eval.
              </EmptyState>
            ) : (
              <div className="table-wrap">
                <table className="data-table">
                  <caption className="visually-hidden">Eval coverage by product</caption>
                  <thead>
                    <tr>
                      <th scope="col">Product</th>
                      <th scope="col">Active documents</th>
                      <th scope="col">Questions</th>
                      <th scope="col">Eval sets</th>
                      <th scope="col">Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {evals.data.products.map((row) => (
                      <tr key={`${row.product}-${row.unscoped}`}>
                        <td>
                          <span className="mono">
                            {row.unscoped ? "all products (unscoped)" : row.product}
                          </span>
                        </td>
                        <td>{formatNumber(row.documents)}</td>
                        <td>{formatNumber(row.questions)}</td>
                        <td>
                          {row.sets.length === 0 ? (
                            <StatusBadge status="NO EVAL SET" tone="warning" />
                          ) : (
                            <span className="field-hint mono" title={row.sets.join(", ")}>
                              {summarizeSets(row.sets)}
                            </span>
                          )}
                        </td>
                        <td>
                          {row.sets.length > 0 ? (
                            <button
                              className="button-link"
                              type="button"
                              onClick={() => selectSet(row.sets[0])}
                            >
                              Use in launcher
                            </button>
                          ) : (
                            <button className="button-link" type="button" onClick={newEvalSet}>
                              Create a set
                            </button>
                          )}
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
                <h2>Editable sets</h2>
                <p className="card-subtitle">
                  YAML files under KB_HOME/eval. Content is validated before saving.
                </p>
              </div>
              <Button
                onClick={() => {
                  setRenameFrom(null);
                  setEditing({
                    name: "new-set.yaml",
                    content:
                      'version: 1\nquestions:\n  - id: example\n    question: "Example question?"\n    category: en-natural\n    source: example\n    product: example\n    external_id: example.html\n',
                  });
                }}
              >
                New set
              </Button>
            </div>
            {sets.error && <p className="field-error">{sets.error}</p>}
            {sets.data && sets.data.length === 0 && (
              <p className="field-hint">No editable set in KB_HOME/eval yet.</p>
            )}
            {sets.data && sets.data.length > 0 && (
              <div className="table-wrap">
                <table className="data-table">
                  <caption className="visually-hidden">Editable eval sets</caption>
                  <thead>
                    <tr>
                      <th scope="col">File</th>
                      <th scope="col">Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {sets.data.map((set) => (
                      <tr key={set.name}>
                        <td className="mono">{set.name}</td>
                        <td>
                          <button
                            className="button-link"
                            type="button"
                            onClick={() => {
                              setRenameFrom(set.name);
                              setEditing(set);
                            }}
                          >
                            Edit YAML
                          </button>{" "}
                          <button
                            className="button-link"
                            type="button"
                            onClick={() => setDeleteName(set.name)}
                          >
                            Delete
                          </button>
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
                <h2>Recent runs</h2>
                <p className="card-subtitle">Select up to two runs to compare.</p>
              </div>
              <Button onClick={() => setCompareOpen(true)} disabled={selected.length !== 2}>
                Compare selected
              </Button>
            </div>
            {evals.data.runs.length === 0 ? (
              <EmptyState title="No evaluation runs yet">Start an evaluation above.</EmptyState>
            ) : (
              <div className="table-wrap">
                <table className="data-table">
                  <caption className="visually-hidden">Recent evaluation runs</caption>
                  <thead>
                    <tr>
                      <th scope="col">Select</th>
                      <th scope="col">Run</th>
                      <th scope="col">Generated</th>
                      <th scope="col">Recall</th>
                      <th scope="col">MRR</th>
                      <th scope="col">p95</th>
                      <th scope="col">Report</th>
                    </tr>
                  </thead>
                  <tbody>
                    {evals.data.runs.map((run) => (
                      <tr key={run.name}>
                        <td>
                          <input
                            type="checkbox"
                            checked={selected.includes(run.name)}
                            onChange={() => toggle(run.name)}
                            aria-label={`Select ${run.name}`}
                          />
                        </td>
                        <td className="mono">{runName(run)}</td>
                        <td>{formatDate(run.generatedAt)}</td>
                        <td>{formatPercent(run.recall, 1)}</td>
                        <td>{formatPercent(run.mrr, 1)}</td>
                        <td>{run.p95Ms} ms</td>
                        <td>
                          <button
                            className="button-link"
                            type="button"
                            onClick={() => setReportName(run.name)}
                          >
                            Open
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>
        </>
      )}
      <Dialog
        open={Boolean(reportName)}
        onDismiss={() => setReportName(null)}
        title="Evaluation report"
        size="lg"
      >
        {reportName && <ReportPanel name={reportName} />}
      </Dialog>
      <Dialog
        open={compareOpen}
        onDismiss={() => setCompareOpen(false)}
        title="Compare evaluation runs"
        size="lg"
      >
        {selected.length === 2 && <ComparePanel names={selected} />}
      </Dialog>
      <Dialog
        open={editing !== null}
        onDismiss={() => setEditing(null)}
        title="Edit eval set"
        description="YAML is validated with the existing EvalSetLoader before it is saved under KB_HOME/eval."
        size="lg"
        footer={
          <>
            <Button onClick={() => setEditing(null)} disabled={saving}>
              Cancel
            </Button>
            <Button variant="primary" loading={saving} onClick={() => void saveSet()}>
              Save set
            </Button>
          </>
        }
      >
        {editing && (
          <div className="stack">
            <TextField
              label="File name"
              value={editing.name}
              onChange={(event) => setEditing({ ...editing, name: event.target.value })}
              hint="Must end in .yaml and stay inside KB_HOME/eval."
            />
            <EvalSetEditor
              content={editing.content}
              onChange={(content) => setEditing({ ...editing, content })}
            />
            <details>
              <summary>Raw YAML</summary>
              <TextAreaField
                label="YAML content"
                value={editing.content}
                onChange={(event) => setEditing({ ...editing, content: event.target.value })}
                rows={18}
                className="mono"
              />
            </details>
            {editorError && (
              <p className="field-error" role="alert">
                {editorError}
              </p>
            )}
          </div>
        )}
      </Dialog>
      <ConfirmDialog
        open={deleteName !== null}
        title="Delete eval set?"
        description={`Delete ${deleteName ?? ""} from KB_HOME/eval? Bundled sets are copied back from the jar when they are used again.`}
        confirmLabel="Delete"
        danger
        busy={deleting}
        onConfirm={() => void removeSet()}
        onDismiss={() => setDeleteName(null)}
      />
    </div>
  );
}

function summarizeSets(sets: string[]): string {
  if (sets.length <= 2) {
    return sets.join(", ");
  }
  return `${sets.slice(0, 2).join(", ")} +${sets.length - 2} more`;
}

function ndcg(report: EvalReport): number {
  const results = report.results ?? [];
  if (results.length === 0) {
    return 0;
  }
  const total = results.reduce((sum, result) => {
    return sum + (result.rank && result.rank > 0 ? 1 / Math.log2(result.rank + 1) : 0);
  }, 0);
  return total / results.length;
}

function errorRate(report: EvalReport): number {
  const results = report.results ?? [];
  if (results.length === 0) {
    return 0;
  }
  return results.filter((result) => result.status !== "HIT").length / results.length;
}

function citationRate(report: EvalReport): number {
  return report.citationChecked ? (report.citationResolvable ?? 0) / report.citationChecked : 0;
}

function termRate(report: EvalReport): number {
  return report.termChecked ? (report.termMatched ?? 0) / report.termChecked : 0;
}

function ReportPanel({ name }: { name: string }) {
  const report = useApi(`eval:report:${name}`, () => fetchEvalReport(name));
  if (report.loading) {
    return <LoadingState label="Loading report…" />;
  }
  if (report.error || !report.data) {
    return <ErrorState title="Report unavailable">{report.error}</ErrorState>;
  }
  return <ReportBody report={report.data} />;
}

function ReportBody({ report }: { report: EvalReport }) {
  return (
    <div className="stack">
      <div className="grid">
        <div className="metric-card">
          <p className="metric-label">Recall</p>
          <p className="metric-value">{formatPercent(report.recallAtK, 1)}</p>
        </div>
        <div className="metric-card">
          <p className="metric-label">MRR</p>
          <p className="metric-value">{formatPercent(report.mrrAtK, 1)}</p>
        </div>
        <div className="metric-card">
          <p className="metric-label">Strict Recall</p>
          <p className="metric-value">{formatPercent(report.strictRecallAtK, 1)}</p>
        </div>
        <div className="metric-card">
          <p className="metric-label">Strict MRR</p>
          <p className="metric-value">{formatPercent(report.strictMrrAtK, 1)}</p>
        </div>
        <div className="metric-card">
          <p className="metric-label">p50</p>
          <p className="metric-value">{report.p50LatencyMs ?? "–"} ms</p>
        </div>
        <div className="metric-card">
          <p className="metric-label">p95</p>
          <p className="metric-value">{report.p95LatencyMs ?? "–"} ms</p>
        </div>
      </div>
      <section>
        <h3>Derived quality indicators</h3>
        <div className="grid">
          <div className="metric-card">
            <p className="metric-label">nDCG@K (derived)</p>
            <p className="metric-value">{formatPercent(ndcg(report), 1)}</p>
            <p className="metric-hint">Binary relevance from the existing result ranks</p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Error rate</p>
            <p className="metric-value">{formatPercent(errorRate(report), 1)}</p>
            <p className="metric-hint">Questions without a HIT</p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Citation resolvable</p>
            <p className="metric-value">{formatPercent(citationRate(report), 1)}</p>
          </div>
          <div className="metric-card">
            <p className="metric-label">Term match</p>
            <p className="metric-value">{formatPercent(termRate(report), 1)}</p>
          </div>
        </div>
      </section>
      <section>
        <h3>PDF extraction quality</h3>
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">
              PDF extraction metrics from the existing report
            </caption>
            <thead>
              <tr>
                <th scope="col">Metric</th>
                <th scope="col">Value</th>
              </tr>
            </thead>
            <tbody>
              {(
                [
                  ["Table section rate", report.table_section_rate, "percent"],
                  ["Table section term rate", report.table_section_term_rate, "percent"],
                  ["Document term rate", report.doc_term_rate, "percent"],
                  ["Table sections", report.table_section_count, "number"],
                  ["Table target total", report.table_target_total, "number"],
                ] as const
              ).map(([label, value, kind]) => (
                <tr key={label}>
                  <td>{label}</td>
                  <td>
                    {typeof value === "number"
                      ? kind === "number"
                        ? formatNumber(value)
                        : formatPercent(value, 1)
                      : "–"}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
      <section>
        <h3>Quality gates</h3>
        <div className="eval-gates">
          {GATES.map((gate) => {
            const value = gate.value(report);
            const pass = gate.inverse ? value <= gate.target : value >= gate.target;
            return (
              <div className="gate-row" key={gate.label}>
                <span>{gate.label}</span>
                <strong className={pass ? "gate-pass" : "gate-fail"}>
                  {gate.inverse ? `${value} ms` : formatPercent(value, 1)} ·{" "}
                  {pass ? "PASS" : "FAIL"}
                </strong>
              </div>
            );
          })}
        </div>
      </section>
      {report.categories && report.categories.length > 0 && (
        <section>
          <h3>Categories</h3>
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">Metrics by category</caption>
              <thead>
                <tr>
                  <th scope="col">Category</th>
                  <th scope="col">Questions</th>
                  <th scope="col">Recall</th>
                  <th scope="col">MRR</th>
                </tr>
              </thead>
              <tbody>
                {report.categories.map((category) => (
                  <tr key={category.category}>
                    <td>{category.category}</td>
                    <td>{category.questions}</td>
                    <td>{formatPercent(category.recallAtK, 1)}</td>
                    <td>{formatPercent(category.mrrAtK, 1)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
      {report.results && report.results.some((result) => result.status !== "HIT") && (
        <section>
          <h3>Non-hit questions</h3>
          <div className="table-wrap">
            <table className="data-table">
              <caption className="visually-hidden">Questions that did not fully hit</caption>
              <thead>
                <tr>
                  <th scope="col">Question</th>
                  <th scope="col">Status</th>
                  <th scope="col">Rank</th>
                  <th scope="col">Latency</th>
                </tr>
              </thead>
              <tbody>
                {report.results
                  .filter((result) => result.status !== "HIT")
                  .map((result) => (
                    <tr key={result.id}>
                      <td>
                        {result.question}
                        <span className="cell-sub">{result.id}</span>
                      </td>
                      <td>
                        <StatusBadge status={result.status} tone="warning" />
                      </td>
                      <td>{result.rank ?? "–"}</td>
                      <td>{result.latencyMs} ms</td>
                    </tr>
                  ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </div>
  );
}

function ComparePanel({ names }: { names: string[] }) {
  const left = useApi(`eval:report:${names[0]}`, () => fetchEvalReport(names[0]));
  const right = useApi(`eval:report:${names[1]}`, () => fetchEvalReport(names[1]));
  if (left.loading || right.loading || !left.data || !right.data) {
    return <LoadingState label="Loading comparison…" />;
  }
  const rows = [
    ["Recall@K", left.data.recallAtK, right.data.recallAtK],
    ["MRR@K", left.data.mrrAtK, right.data.mrrAtK],
    ["Strict Recall", left.data.strictRecallAtK, right.data.strictRecallAtK],
    ["Strict MRR", left.data.strictMrrAtK, right.data.strictMrrAtK],
    ["p50 latency", left.data.p50LatencyMs, right.data.p50LatencyMs],
    ["p95 latency", left.data.p95LatencyMs, right.data.p95LatencyMs],
  ] as const;
  return (
    <div className="table-wrap">
      <table className="data-table">
        <caption>
          Comparison of {names[0]} and {names[1]}
        </caption>
        <thead>
          <tr>
            <th scope="col">Metric</th>
            <th scope="col">{names[0]}</th>
            <th scope="col">{names[1]}</th>
            <th scope="col">Delta</th>
          </tr>
        </thead>
        <tbody>
          {rows.map(([label, a, b]) => {
            const av = typeof a === "number" ? a : 0;
            const bv = typeof b === "number" ? b : 0;
            const delta = bv - av;
            return (
              <tr key={label}>
                <td>{label}</td>
                <td>
                  {typeof a === "number"
                    ? label.includes("latency")
                      ? `${a} ms`
                      : formatPercent(a, 1)
                    : "–"}
                </td>
                <td>
                  {typeof b === "number"
                    ? label.includes("latency")
                      ? `${b} ms`
                      : formatPercent(b, 1)
                    : "–"}
                </td>
                <td
                  className={
                    delta < 0 && label.includes("latency")
                      ? "gate-pass"
                      : delta > 0 && !label.includes("latency")
                        ? "gate-pass"
                        : "gate-fail"
                  }
                >
                  {delta > 0 ? "+" : ""}
                  {label.includes("latency") ? `${delta} ms` : formatPercent(delta, 1)}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
      <Callout tone="info" title="Quality gate policy">
        The thresholds shown in the report view are display defaults; adjust them in the frontend
        when the project adopts a formal gate policy. The metrics come directly from the existing
        evaluation report JSON.
      </Callout>
    </div>
  );
}
