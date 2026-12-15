import { useState } from "react";
import { Link } from "react-router-dom";
import { fetchRanking, resetRankingProfile, saveRankingProfile } from "../../api/admin";
import type {
  RankingAnchorRule,
  RankingCanonicalRule,
  RankingProductView,
  RankingProfilePayload,
} from "../../types/api";
import { useApi } from "../../hooks/useApi";
import { formatDate, formatNumber } from "../../utils/format";
import {
  Button,
  Callout,
  Card,
  Dialog,
  ErrorState,
  LoadingState,
  StatusBadge,
  useToast,
} from "../../components/ui";
import { ConfirmDialog } from "../../components/feedback/ConfirmDialog";
import { PageHeader } from "../../components/layout/PageHeader";
import { CheckboxField, SelectField } from "../../components/forms/Controls";

const INHERIT = "";

export function AdminRankingPage() {
  const ranking = useApi("admin:ranking", fetchRanking);
  const [editing, setEditing] = useState<RankingProductView | null>(null);
  const [form, setForm] = useState<RankingProfilePayload>({});
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [resetName, setResetName] = useState<string | null>(null);
  const [resetting, setResetting] = useState(false);
  const { showToast } = useToast();

  if (ranking.loading && !ranking.data) {
    return <LoadingState label="Loading ranking profiles…" />;
  }
  if (ranking.error || !ranking.data) {
    return (
      <ErrorState
        title="Ranking profiles unavailable"
        action={<Button onClick={ranking.reload}>Retry</Button>}
      >
        {ranking.error}
      </ErrorState>
    );
  }

  function openEditor(row: RankingProductView) {
    setEditing(row);
    setForm(row.override ?? {});
    setError(null);
  }

  async function save() {
    if (!editing) {
      return;
    }
    setSaving(true);
    setError(null);
    try {
      await saveRankingProfile(editing.product, form, editing.rev);
      showToast("Ranking profile saved.", "success");
      setEditing(null);
      ranking.reload();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Save failed.");
    } finally {
      setSaving(false);
    }
  }

  async function reset() {
    if (!resetName) {
      return;
    }
    setResetting(true);
    try {
      await resetRankingProfile(resetName);
      showToast("Ranking profile reset.", "success");
      setResetName(null);
      ranking.reload();
    } catch (cause) {
      showToast(cause instanceof Error ? cause.message : "Reset failed.", "danger");
    } finally {
      setResetting(false);
    }
  }

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin · Quality"
        title="Ranking"
        lead="Per-product ranking settings, saved in Derby and applied without a restart. No DB row keeps the YAML/global defaults."
        actions={
          <Link className="button secondary" to="/admin/evals">
            Measure in the Evaluation Lab
          </Link>
        }
      />
      {ranking.data.parseErrors.length > 0 && (
        <Callout tone="warning" title="Invalid stored profiles">
          {ranking.data.parseErrors.join(" · ")}
        </Callout>
      )}
      {ranking.data.coverageError && (
        <Callout tone="info" title="Evaluation coverage unavailable">
          {ranking.data.coverageError}
        </Callout>
      )}
      <Card
        title="Products"
        description="A DB profile overrides matching fields of the YAML profile; missing fields inherit."
      >
        <div className="table-wrap">
          <table className="data-table">
            <caption className="visually-hidden">Ranking profiles by product</caption>
            <thead>
              <tr>
                <th scope="col">Product</th>
                <th scope="col">Docs</th>
                <th scope="col">Eval questions</th>
                <th scope="col">Source</th>
                <th scope="col">Rev</th>
                <th scope="col">Updated</th>
                <th scope="col">Action</th>
              </tr>
            </thead>
            <tbody>
              {ranking.data.products.map((row) => (
                <tr key={row.product}>
                  <td>
                    <span className="mono">{row.product}</span>
                    {row.label && <span className="cell-sub">{row.label}</span>}
                  </td>
                  <td>{formatNumber(row.documents)}</td>
                  <td>{formatNumber(row.questions)}</td>
                  <td>
                    <StatusBadge
                      status={row.fromDatabase ? "DB" : row.fromYaml ? "YAML" : "GLOBAL"}
                      tone={row.fromDatabase ? "success" : row.fromYaml ? "warning" : "neutral"}
                    />
                  </td>
                  <td>{row.rev || "–"}</td>
                  <td>{formatDate(row.updatedAt)}</td>
                  <td>
                    <button className="button-link" type="button" onClick={() => openEditor(row)}>
                      Edit
                    </button>{" "}
                    <button
                      className="button-link"
                      type="button"
                      onClick={() => setResetName(row.product)}
                      disabled={!row.fromDatabase}
                    >
                      Reset
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {ranking.data.products.length === 0 && (
          <p className="field-hint">No products found in the corpus, YAML or eval sets.</p>
        )}
      </Card>

      <Dialog
        open={editing !== null}
        onDismiss={() => setEditing(null)}
        title={`Ranking profile: ${editing?.product ?? ""}`}
        description="Empty means inherit from YAML/global. Explicit values become DB overrides."
        size="lg"
        footer={
          <>
            <Button onClick={() => setEditing(null)} disabled={saving}>
              Cancel
            </Button>
            <Button variant="primary" loading={saving} onClick={() => void save()}>
              Save profile
            </Button>
          </>
        }
      >
        {editing && <RankingEditor row={editing} form={form} onChange={setForm} error={error} />}
      </Dialog>

      <ConfirmDialog
        open={resetName !== null}
        title="Reset ranking profile?"
        description={`Delete the DB override for ${resetName ?? ""}? The YAML/global defaults apply again.`}
        confirmLabel="Reset"
        danger
        busy={resetting}
        onConfirm={() => void reset()}
        onDismiss={() => setResetName(null)}
      />
    </div>
  );
}

function RankingEditor({
  row,
  form,
  onChange,
  error,
}: {
  row: RankingProductView;
  form: RankingProfilePayload;
  onChange: (next: RankingProfilePayload) => void;
  error: string | null;
}) {
  const effective = row.effective;
  const anchors = form.anchors ?? effective.anchors ?? [];
  const canonicalRules = form.canonicalRules ?? effective.canonicalRules ?? [];

  function set<K extends keyof RankingProfilePayload>(key: K, value: RankingProfilePayload[K]) {
    onChange({ ...form, [key]: value });
  }

  function number(key: keyof RankingProfilePayload, raw: string) {
    if (raw.trim() === "") {
      set(key, null);
      return;
    }
    const parsed = Number(raw);
    set(key, Number.isFinite(parsed) ? (parsed as never) : null);
  }

  function bool(key: keyof RankingProfilePayload, raw: string) {
    set(key, raw === INHERIT ? null : raw === "true");
  }

  function list(key: "tableBoostQueryTerms", raw: string) {
    const items = raw
      .split(",")
      .map((item) => item.trim())
      .filter(Boolean);
    set(key, items.length === 0 ? null : items);
  }

  function updateAnchor(index: number, patch: Partial<RankingAnchorRule>) {
    const next = anchors.map((anchor, current) =>
      current === index ? { ...anchor, ...patch } : anchor,
    );
    set("anchors", next);
  }

  function updateRule(index: number, patch: Partial<RankingCanonicalRule>) {
    const next = canonicalRules.map((rule, current) =>
      current === index ? { ...rule, ...patch } : rule,
    );
    set("canonicalRules", next);
  }

  return (
    <div className="stack">
      <section>
        <h3>Query and fusion</h3>
        <div className="form-grid">
          <SelectField
            label="BM25 operator"
            value={form.bm25Operator ?? INHERIT}
            onChange={(event) =>
              set(
                "bm25Operator",
                event.target.value === INHERIT ? null : (event.target.value as "AND" | "OR"),
              )
            }
            options={[
              { value: INHERIT, label: `Inherit (${effective.bm25Operator ?? "built-in"})` },
              { value: "AND", label: "AND" },
              { value: "OR", label: "OR" },
            ]}
          />
          <NumField
            label="RRF BM25 weight"
            value={form.rrfBm25Weight}
            placeholder={effective.rrfBm25Weight}
            onChange={(raw) => number("rrfBm25Weight", raw)}
          />
          <NumField
            label="RRF vector weight"
            value={form.rrfVectorWeight}
            placeholder={effective.rrfVectorWeight}
            onChange={(raw) => number("rrfVectorWeight", raw)}
          />
          <NumField
            label="Max chunks per document"
            value={form.maxChunksPerDoc}
            placeholder={effective.maxChunksPerDoc}
            onChange={(raw) => number("maxChunksPerDoc", raw)}
          />
        </div>
      </section>

      <section>
        <h3>Ranking phases</h3>
        <div className="form-grid">
          <BoolField
            label="Table branch"
            value={form.tableBranchEnabled}
            effective={effective.tableBranchEnabled}
            onChange={(raw) => bool("tableBranchEnabled", raw)}
          />
          <NumField
            label="Table branch weight"
            value={form.tableBranchWeight}
            placeholder={effective.tableBranchWeight}
            onChange={(raw) => number("tableBranchWeight", raw)}
          />
          <NumField
            label="Table boost"
            value={form.tableBoost}
            placeholder={effective.tableBoost}
            onChange={(raw) => number("tableBoost", raw)}
          />
          <label className="field">
            <span className="field-label">Table boost query terms</span>
            <input
              className="control"
              value={(form.tableBoostQueryTerms ?? []).join(", ")}
              placeholder="comma-separated; empty = every query"
              onChange={(event) => list("tableBoostQueryTerms", event.target.value)}
            />
          </label>
          <BoolField
            label="Heading token rerank"
            value={form.headingTokenRerank}
            effective={effective.headingTokenRerank}
            onChange={(raw) => bool("headingTokenRerank", raw)}
          />
          <NumField
            label="Heading vector boost"
            value={form.headingVectorBoost}
            placeholder={effective.headingVectorBoost}
            onChange={(raw) => number("headingVectorBoost", raw)}
          />
          <NumField
            label="MMR lambda (1 = diversity off)"
            value={form.mmrLambda}
            placeholder={effective.mmrLambda}
            onChange={(raw) => number("mmrLambda", raw)}
          />
          <BoolField
            label="Cross-encoder"
            value={form.crossEncoderEnabled}
            effective={effective.crossEncoderEnabled}
            onChange={(raw) => bool("crossEncoderEnabled", raw)}
          />
          <NumField
            label="Cross-encoder top N"
            value={form.crossEncoderTopN}
            placeholder={effective.crossEncoderTopN}
            onChange={(raw) => number("crossEncoderTopN", raw)}
          />
          <BoolField
            label="Passage rerank"
            value={form.passageRerankEnabled}
            effective={effective.passageRerankEnabled}
            onChange={(raw) => bool("passageRerankEnabled", raw)}
          />
        </div>
      </section>

      <section>
        <h3>Post-fusion boosts</h3>
        <div className="form-grid">
          <NumField
            label="Document authority boost"
            value={form.docAuthorityBoost}
            placeholder={effective.docAuthorityBoost}
            onChange={(raw) => number("docAuthorityBoost", raw)}
          />
          <NumField
            label="Navigation penalty"
            value={form.navigationPenalty}
            placeholder={effective.navigationPenalty}
            onChange={(raw) => number("navigationPenalty", raw)}
          />
          <NumField
            label="Appendix penalty"
            value={form.appendixPenalty}
            placeholder={effective.appendixPenalty}
            onChange={(raw) => number("appendixPenalty", raw)}
          />
        </div>
      </section>

      <section>
        <h3>Anchors</h3>
        {anchors.map((anchor, index) => (
          <div className="form-grid" key={index}>
            <label className="field">
              <span className="field-label">When any</span>
              <input
                className="control"
                value={(anchor.whenAny ?? []).join(", ")}
                onChange={(event) => updateAnchor(index, { whenAny: csv(event.target.value) })}
              />
            </label>
            <label className="field">
              <span className="field-label">Text</span>
              <input
                className="control"
                value={anchor.text ?? ""}
                onChange={(event) => updateAnchor(index, { text: event.target.value })}
              />
            </label>
            <NumField
              label="Title boost"
              value={anchor.titleBoost}
              onChange={(raw) =>
                updateAnchor(index, { titleBoost: raw === "" ? undefined : Number(raw) })
              }
            />
            <NumField
              label="Heading boost"
              value={anchor.headingBoost}
              onChange={(raw) =>
                updateAnchor(index, { headingBoost: raw === "" ? undefined : Number(raw) })
              }
            />
            <button
              className="button-link"
              type="button"
              onClick={() =>
                set(
                  "anchors",
                  anchors.filter((_, current) => current !== index),
                )
              }
            >
              Remove
            </button>
          </div>
        ))}
        <Button size="sm" onClick={() => set("anchors", [...anchors, {}])}>
          Add anchor
        </Button>
        <CheckboxField
          label="Anchor list is an override (otherwise YAML applies)"
          checked={form.anchors != null}
          onChange={(checked) => set("anchors", checked ? anchors : null)}
        />
      </section>

      <section>
        <h3>Canonical rules</h3>
        {canonicalRules.map((rule, index) => (
          <div className="form-grid" key={index}>
            <label className="field">
              <span className="field-label">When any</span>
              <input
                className="control"
                value={(rule.whenAny ?? []).join(", ")}
                onChange={(event) => updateRule(index, { whenAny: csv(event.target.value) })}
              />
            </label>
            <label className="field">
              <span className="field-label">Append</span>
              <input
                className="control"
                value={rule.append ?? ""}
                onChange={(event) => updateRule(index, { append: event.target.value })}
              />
            </label>
            <button
              className="button-link"
              type="button"
              onClick={() =>
                set(
                  "canonicalRules",
                  canonicalRules.filter((_, current) => current !== index),
                )
              }
            >
              Remove
            </button>
          </div>
        ))}
        <Button size="sm" onClick={() => set("canonicalRules", [...canonicalRules, {}])}>
          Add rule
        </Button>
        <CheckboxField
          label="Rule list is an override (otherwise YAML applies)"
          checked={form.canonicalRules != null}
          onChange={(checked) => set("canonicalRules", checked ? canonicalRules : null)}
        />
      </section>

      {error && (
        <p className="field-error" role="alert">
          {error}
        </p>
      )}
    </div>
  );
}

function NumField({
  label,
  value,
  placeholder,
  onChange,
}: {
  label: string;
  value: number | null | undefined;
  placeholder?: number | null;
  onChange: (raw: string) => void;
}) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <input
        className="control"
        type="number"
        value={value ?? ""}
        placeholder={placeholder == null ? "inherit" : String(placeholder)}
        onChange={(event) => onChange(event.target.value)}
      />
    </label>
  );
}

function BoolField({
  label,
  value,
  effective,
  onChange,
}: {
  label: string;
  value: boolean | null | undefined;
  effective?: boolean | null;
  onChange: (raw: string) => void;
}) {
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <select
        className="control"
        value={value == null ? INHERIT : String(value)}
        onChange={(event) => onChange(event.target.value)}
      >
        <option value={INHERIT}>
          Inherit ({effective == null ? "default" : String(effective)})
        </option>
        <option value="true">true</option>
        <option value="false">false</option>
      </select>
    </label>
  );
}

function csv(value: string): string[] {
  return value
    .split(",")
    .map((item) => item.trim())
    .filter(Boolean);
}
