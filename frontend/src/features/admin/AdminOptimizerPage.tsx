import { useState } from "react";
import { Link, useNavigate } from "react-router-dom";
import {
  fetchEvals,
  fetchOptimizerCoverage,
  fetchOptimizerPolicies,
  fetchOptimizerRuns,
  saveOptimizerPolicy,
  startOptimizer,
} from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { formatDate } from "../../utils/format";
import {
  Button,
  Callout,
  Card,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";
import { SelectField } from "../../components/forms/Controls";

export function AdminOptimizerPage() {
  const evals = useApi("admin:evals", fetchEvals);
  const policies = useApi("admin:optimizer-policies", fetchOptimizerPolicies);
  const runs = useApi("admin:optimizer-runs", fetchOptimizerRuns);
  const [product, setProduct] = useState("");
  const [evalFile, setEvalFile] = useState("");
  const [policy, setPolicy] = useState("default");
  const [mode, setMode] = useState("hybrid");
  const [topK, setTopK] = useState(10);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [editingPolicy, setEditingPolicy] = useState<string | null>(null);
  const [policyName, setPolicyName] = useState("custom");
  const [policyRev, setPolicyRev] = useState(0);
  const [savingPolicy, setSavingPolicy] = useState(false);
  const coverage = useApi(`admin:optimizer-coverage:${evalFile}|${policy}`, (signal) =>
    evalFile ? fetchOptimizerCoverage(evalFile, policy, signal) : Promise.resolve([]),
  );
  const navigate = useNavigate();
  const { showToast } = useToast();

  const coverageRows = coverage.data ?? [];
  const selectedCoverage = coverageRows.find((row) => row.product === product) ?? null;
  const files = evals.data?.files.filter((file) => file.runnable).map((file) => file.name) ?? [];
  const canStart = Boolean(product && evalFile && selectedCoverage?.eligible && !busy);

  async function start() {
    setBusy(true);
    setError(null);
    try {
      const run = await startOptimizer({
        product,
        evalFile,
        policy,
        mode,
        topK,
      });
      showToast("Optimization started.", "success");
      void navigate(`/admin/optimizer/runs/${run.id}`);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Start failed.");
    } finally {
      setBusy(false);
    }
  }

  async function savePolicy() {
    if (!editingPolicy) {
      return;
    }
    setSavingPolicy(true);
    try {
      await saveOptimizerPolicy(policyName, editingPolicy, policyRev);
      showToast("Policy saved.", "success");
      setEditingPolicy(null);
      policies.reload();
      coverage.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Policy save failed.", "danger");
    } finally {
      setSavingPolicy(false);
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin · Quality"
        title="Ranking optimizer"
        lead="Bounded, deterministic optimization of one product against a structured policy. Nothing is applied without confirmation."
        actions={
          <Link className="button secondary" to="/admin/ranking">
            Ranking profiles
          </Link>
        }
      />
      {error && (
        <p className="field-error" role="alert">
          {error}
        </p>
      )}

      <Card
        title="Start a run"
        description="Only products with enough questions per split are usable."
      >
        <div className="form-grid">
          <SelectField
            label="Product"
            value={product}
            onChange={(event) => setProduct(event.target.value)}
            hint={evalFile ? undefined : "Select an eval set first."}
            options={[
              { value: "", label: "Choose a product" },
              ...coverageRows.map((row) => ({
                value: row.product,
                label: `${row.product} — ${row.tune}/${row.validate} tune/validate${
                  row.exploratory ? " (exploratory)" : ""
                }${row.eligible ? "" : " (blocked)"}`,
                disabled: !row.eligible,
              })),
            ]}
          />
          <SelectField
            label="Eval set"
            value={evalFile}
            onChange={(event) => {
              setEvalFile(event.target.value);
              setProduct("");
              setError(null);
            }}
            options={[
              { value: "", label: "Choose an eval set" },
              ...files.map((name) => ({ value: name, label: name })),
            ]}
          />
          <SelectField
            label="Policy"
            value={policy}
            onChange={(event) => setPolicy(event.target.value)}
            options={(policies.data ?? []).map((row) => ({
              value: row.name,
              label: row.builtIn ? `${row.name} (built-in)` : row.name,
            }))}
          />
          <SelectField
            label="Mode"
            value={mode}
            onChange={(event) => setMode(event.target.value)}
            options={[
              { value: "hybrid", label: "Hybrid" },
              { value: "keyword", label: "Keyword" },
            ]}
          />
          <label className="field">
            <span className="field-label">Top K</span>
            <input
              className="input"
              type="number"
              min={1}
              max={20}
              value={topK}
              onChange={(event) => setTopK(Number(event.target.value))}
            />
          </label>
          <div className="form-actions">
            <Button
              variant="primary"
              loading={busy}
              disabled={!canStart}
              onClick={() => void start()}
            >
              Start optimization
            </Button>
          </div>
        </div>
        {selectedCoverage && !selectedCoverage.eligible && (
          <Callout tone="warning" title="Product not optimizable">
            {selectedCoverage.reason ??
              "This product does not have enough tune/validate questions in the selected eval set."}
          </Callout>
        )}
      </Card>

      {evalFile && (
        <Card
          title="Coverage"
          description="Tune/validate questions per product in the selected eval set."
        >
          {coverage.loading ? (
            <LoadingState label="Loading coverage…" />
          ) : coverage.error ? (
            <ErrorState
              title="Coverage unavailable"
              action={<Button onClick={coverage.reload}>Retry</Button>}
            >
              {coverage.error}
            </ErrorState>
          ) : coverageRows.length === 0 ? (
            <p className="field-hint">This eval set has no product-scoped questions.</p>
          ) : (
            <div className="table-wrap">
              <table className="data-table responsive-table optimizer-coverage">
                <caption className="visually-hidden">Optimizer coverage for {evalFile}</caption>
                <thead>
                  <tr>
                    <th scope="col">Product</th>
                    <th scope="col">Tune</th>
                    <th scope="col">Validate</th>
                    <th scope="col">Status</th>
                    <th scope="col">Reason</th>
                  </tr>
                </thead>
                <tbody>
                  {coverageRows.map((row) => (
                    <tr key={row.product}>
                      <td className="mono" data-label="Product">
                        {row.product}
                      </td>
                      <td data-label="Tune">{row.tune}</td>
                      <td data-label="Validate">{row.validate}</td>
                      <td data-label="Status">
                        <StatusBadge
                          status={
                            row.eligible ? (row.exploratory ? "EXPLORATORY" : "READY") : "BLOCKED"
                          }
                          tone={row.eligible ? (row.exploratory ? "warning" : "success") : "danger"}
                        />
                      </td>
                      <td data-label="Reason">{row.reason ?? "–"}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      )}

      <Card
        title="Policies"
        description="Built-in defaults mirror the documented quality and latency standards."
      >
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">Optimizer policies</caption>
            <thead>
              <tr>
                <th scope="col">Name</th>
                <th scope="col">Source</th>
                <th scope="col">Rev</th>
                <th scope="col">Updated</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {(policies.data ?? []).map((row) => (
                <tr key={row.name}>
                  <td className="mono">{row.name}</td>
                  <td>
                    <StatusBadge
                      status={row.builtIn ? "BUILT-IN" : "DB"}
                      tone={row.builtIn ? "neutral" : "success"}
                    />
                  </td>
                  <td>{row.rev || "–"}</td>
                  <td>{formatDate(row.updatedAt)}</td>
                  <td>
                    <button
                      className="button-link"
                      type="button"
                      onClick={() => {
                        setEditingPolicy(row.policyJson);
                        setPolicyName(row.builtIn ? "custom" : row.name);
                        setPolicyRev(row.rev);
                      }}
                    >
                      Edit JSON
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </Card>

      <Card
        title="History"
        description="Each run keeps its policy, baseline and candidate metrics."
      >
        {runs.data && runs.data.length === 0 ? (
          <p className="field-hint">No optimizer runs yet.</p>
        ) : (
          <div className="table-wrap">
            <table className="data-table responsive-table">
              <caption className="visually-hidden">Optimizer runs</caption>
              <thead>
                <tr>
                  <th scope="col">Run</th>
                  <th scope="col">Product</th>
                  <th scope="col">Status</th>
                  <th scope="col">Created</th>
                  <th scope="col">Open</th>
                </tr>
              </thead>
              <tbody>
                {(runs.data ?? []).map((run) => (
                  <tr key={run.id}>
                    <td className="mono" data-label="Run">
                      {run.id}
                    </td>
                    <td data-label="Product">{run.product}</td>
                    <td data-label="Status">
                      <StatusBadge status={run.status} />
                    </td>
                    <td data-label="Created">{formatDate(run.createdAt)}</td>
                    <td data-label="Open">
                      <Link className="button-link" to={`/admin/optimizer/runs/${run.id}`}>
                        Details
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>

      {editingPolicy !== null && (
        <Card title="Edit policy JSON" description="Unknown keys and invalid ranges are rejected.">
          <div className="stack">
            <label className="field">
              <span className="field-label">Name</span>
              <input
                className="input"
                value={policyName}
                onChange={(event) => setPolicyName(event.target.value)}
              />
            </label>
            <label className="field">
              <span className="field-label">Policy JSON</span>
              <textarea
                className="input mono"
                rows={18}
                value={editingPolicy}
                onChange={(event) => setEditingPolicy(event.target.value)}
              />
            </label>
            <div className="form-actions">
              <Button onClick={() => setEditingPolicy(null)} disabled={savingPolicy}>
                Cancel
              </Button>
              <Button variant="primary" loading={savingPolicy} onClick={() => void savePolicy()}>
                Save policy
              </Button>
            </div>
          </div>
        </Card>
      )}
    </div>
  );
}
