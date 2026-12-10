import { useState } from "react";
import type { SourceConfig } from "../../types/api";
import { TextAreaField } from "../../components/forms/Controls";

type RawConfig = Record<string, unknown>;

interface Field {
  key: string;
  label: string;
  type?: "text" | "number" | "boolean" | "list";
  hint?: string;
}

const DIRECTORY_FIELDS: Field[] = [
  { key: "includeGlob", label: "Include glob", hint: "e.g. *.pdf; empty uses *" },
  { key: "excludeGlob", label: "Exclude glob", hint: "e.g. draft-*" },
];

const FIELDS: Record<string, Field[]> = {
  PDF_DIR: DIRECTORY_FIELDS,
  DOC_DIR: DIRECTORY_FIELDS,
  HTML_DIR: [
    ...DIRECTORY_FIELDS,
    {
      key: "mainSelector",
      label: "Main content selector",
      hint: "CSS selector; empty uses main, article, [role=main], body",
    },
  ],
  GIT_REPO: [
    { key: "ref", label: "Branch or tag", hint: "Empty uses main" },
    { key: "subdir", label: "Subdirectory", hint: "Path inside the repository" },
    { key: "shallow", label: "Shallow clone", type: "boolean" },
    { key: "update", label: "Update existing clone", type: "boolean" },
  ],
  CONFLUENCE: [
    { key: "spaceKey", label: "Space key" },
    { key: "auth", label: "Auth mode", hint: "bearer or basic" },
    { key: "username", label: "Account e-mail", hint: "Only for basic auth" },
    { key: "tokenEnv", label: "Token environment variable", hint: "Never put the token here" },
    { key: "cql", label: "CQL filter", hint: "Optional Confluence query" },
    { key: "pageSize", label: "Page size", type: "number" },
    { key: "incremental", label: "Incremental sync", type: "boolean" },
  ],
  PUBLIC_WEB: [
    {
      key: "mainSelector",
      label: "Main content selector",
      hint: "CSS selector; empty uses main, article, [role=main], body",
    },
    { key: "includeGlob", label: "Include glob" },
    { key: "excludeGlob", label: "Exclude glob" },
    { key: "sitemap", label: "Sitemap URL", hint: "Optional XML sitemap" },
    { key: "maxPages", label: "Maximum pages", type: "number", hint: "0 means no limit" },
    { key: "requestDelayMs", label: "Delay between requests (ms)", type: "number" },
    { key: "userAgent", label: "User-Agent" },
  ],
  SITE_CRAWL: [
    { key: "maxDepth", label: "Maximum depth", type: "number" },
    { key: "maxPages", label: "Maximum pages", type: "number", hint: "0 means no limit" },
    {
      key: "includeGlobs",
      label: "Include globs",
      type: "list",
      hint: "Comma-separated; empty means every same-origin page",
    },
    {
      key: "excludeGlobs",
      label: "Exclude globs",
      type: "list",
      hint: "Comma-separated",
    },
    { key: "requestDelayMs", label: "Delay between requests (ms)", type: "number" },
    { key: "userAgent", label: "User-Agent" },
  ],
  IBM_DOCS: [],
};

/**
 * Structured editor for the common per-kind source options. The raw JSON stays
 * available for keys that this form does not know; nothing is dropped when the
 * form is opened or saved.
 */
export function SourceAdvancedConfig({
  kind,
  value,
  defaults,
  onChange,
}: {
  kind: string;
  value: string;
  defaults: SourceConfig;
  onChange: (value: string) => void;
}) {
  let config: RawConfig;
  try {
    const parsed: unknown = JSON.parse(value || "{}");
    if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("Configuration must be a JSON object.");
    }
    config = parsed as RawConfig;
  } catch (cause) {
    return (
      <div className="stack">
        <p className="field-error" role="alert">
          The configuration JSON is invalid:{" "}
          {cause instanceof Error ? cause.message : "unknown error"}
        </p>
        <TextAreaField
          label="Raw configuration (JSON)"
          value={value}
          onChange={(event) => onChange(event.target.value)}
          rows={12}
          className="mono"
        />
      </div>
    );
  }

  const fields = FIELDS[kind] ?? [];

  function update(key: string, next: unknown) {
    const copy = { ...config };
    if (next === undefined || next === null || next === "") {
      delete copy[key];
    } else {
      copy[key] = next;
    }
    onChange(JSON.stringify(copy, null, 2));
  }

  function textValue(key: string): string {
    const current = config[key];
    return typeof current === "string" || typeof current === "number" ? String(current) : "";
  }

  function boolValue(key: string): string {
    const current = config[key];
    return current === true ? "true" : current === false ? "false" : "";
  }

  function listValue(key: string): string {
    const current = config[key];
    return Array.isArray(current) ? current.map((item) => String(item)).join(", ") : "";
  }

  return (
    <div className="stack">
      <p className="field-hint">
        Kind-specific options. Leave a field empty to keep the connector default. Unknown keys are
        preserved and stay editable in the raw JSON.
      </p>
      {fields.length > 0 && (
        <div className="form-grid">
          {fields.map((field) => {
            if (field.type === "boolean") {
              return (
                <label className="field" key={field.key}>
                  <span className="field-label">{field.label}</span>
                  <select
                    className="control"
                    value={boolValue(field.key)}
                    onChange={(event) =>
                      update(
                        field.key,
                        event.target.value === "" ? undefined : event.target.value === "true",
                      )
                    }
                  >
                    <option value="">Connector default</option>
                    <option value="true">true</option>
                    <option value="false">false</option>
                  </select>
                  {field.hint && <span className="field-hint">{field.hint}</span>}
                </label>
              );
            }
            if (field.type === "list") {
              return (
                <ListField
                  key={`${field.key}-${listValue(field.key)}`}
                  label={field.label}
                  hint={field.hint}
                  value={listValue(field.key)}
                  onCommit={(raw) => {
                    const items = raw
                      .split(",")
                      .map((item) => item.trim())
                      .filter(Boolean);
                    update(field.key, items.length === 0 ? undefined : items);
                  }}
                />
              );
            }
            const formatted = textValue(field.key);
            return (
              <label className="field" key={field.key}>
                <span className="field-label">{field.label}</span>
                <input
                  className="control"
                  type={field.type === "number" ? "number" : "text"}
                  min={field.type === "number" ? 0 : undefined}
                  value={formatted}
                  placeholder={defaultHint(defaults, field.key)}
                  onChange={(event) => {
                    if (field.type === "number") {
                      const raw = event.target.value;
                      const parsed = Number.parseInt(raw, 10);
                      update(field.key, raw === "" || Number.isNaN(parsed) ? undefined : parsed);
                      return;
                    }
                    update(
                      field.key,
                      event.target.value.trim() === "" ? undefined : event.target.value,
                    );
                  }}
                />
                {field.hint && <span className="field-hint">{field.hint}</span>}
              </label>
            );
          })}
        </div>
      )}
      {fields.length === 0 && (
        <p className="field-hint">
          This source kind has no extra options here. Use the raw JSON below for connector specific
          keys.
        </p>
      )}
      <details>
        <summary>Raw JSON configuration</summary>
        <TextAreaField
          label="Configuration JSON"
          value={value}
          onChange={(event) => onChange(event.target.value)}
          rows={12}
          className="mono"
        />
      </details>
    </div>
  );
}

function ListField({
  label,
  hint,
  value,
  onCommit,
}: {
  label: string;
  hint?: string;
  value: string;
  onCommit: (value: string) => void;
}) {
  const [draft, setDraft] = useState(value);
  return (
    <label className="field">
      <span className="field-label">{label}</span>
      <input
        className="control"
        type="text"
        value={draft}
        placeholder="comma-separated"
        onChange={(event) => setDraft(event.target.value)}
        onBlur={() => onCommit(draft)}
      />
      {hint && <span className="field-hint">{hint}</span>}
    </label>
  );
}

function defaultHint(defaults: SourceConfig, key: string): string | undefined {
  const value = defaults[key];
  if (typeof value === "string" && value !== "") {
    return `default: ${value}`;
  }
  if (typeof value === "number" || typeof value === "boolean") {
    return `default: ${String(value)}`;
  }
  return undefined;
}
