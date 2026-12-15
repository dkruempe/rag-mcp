import { fetchSettings } from "../../api/admin";
import { useApi } from "../../hooks/useApi";
import { Callout, ErrorState, LoadingState } from "../../components/ui";
import { KeyValueList } from "../../components/tables/MetricCard";
import { PageHeader } from "../../components/layout/PageHeader";

export function AdminSettingsPage() {
  const settings = useApi("admin:settings", fetchSettings);
  if (settings.loading && !settings.data) {
    return <LoadingState label="Loading settings…" />;
  }
  if (settings.error || !settings.data) {
    return <ErrorState title="Settings unavailable">{settings.error}</ErrorState>;
  }
  return (
    <div className="stack">
      <PageHeader
        eyebrow="Admin"
        title="Settings"
        lead="Read-only runtime configuration resolved at startup."
      />
      <KeyValueList
        title="Active configuration"
        items={[
          { label: "Version", value: settings.data.version },
          {
            label: "Database URL",
            value: <code>{settings.data.dbUrl}</code>,
            hint: "System of record. Relative paths are resolved against KB_HOME.",
          },
          {
            label: "Index path",
            value: <code>{settings.data.indexPath}</code>,
            hint: "Lucene index derived from the database; rebuildable at any time.",
          },
          { label: "Embedding model", value: settings.data.embeddingModel },
          {
            label: "Admin enabled",
            value: settings.data.adminEnabled ? "yes" : "no",
            hint: "Set by KB_ADMIN_ENABLED and requires a password.",
          },
          { label: "MCP path", value: <code>{settings.data.mcpPath}</code> },
          { label: "MCP transport", value: settings.data.mcpTransport },
        ]}
      />
      <KeyValueList
        title="Ranking"
        items={[
          { label: "Cross-encoder rerank", value: settings.data.rerankEnabled ? "enabled" : "off" },
          {
            label: "Rerank products",
            value: settings.data.rerankProducts.length
              ? settings.data.rerankProducts.join(", ")
              : "none",
          },
          {
            label: "RRF BM25 weight",
            value: String(settings.data.rrfBm25Weight),
            hint: "Fusion weight of the lexical branch; higher favours exact words.",
          },
          {
            label: "RRF vector weight",
            value: String(settings.data.rrfVectorWeight),
            hint: "Fusion weight of the embedding branch; higher favours paraphrases.",
          },
          {
            label: "Table boost",
            value: String(settings.data.tableBoost),
            hint: "Score multiplier for table-shaped chunks; 0 disables the boost.",
          },
          {
            label: "Table boost products",
            value: settings.data.tableBoostProducts.length
              ? settings.data.tableBoostProducts.join(", ")
              : "all",
          },
          {
            label: "Table branch",
            value: settings.data.tableBranchEnabled ? "enabled" : "off",
            hint: "Adds a dedicated lookup branch for table-heavy questions.",
          },
        ]}
      />
      <Callout tone="info" title="Change configuration outside the UI">
        Database, index, embedding, admin, MCP and ranking settings come from environment variables
        or <code>application.yml</code> and a restart. This page never accepts secrets. Ranking is
        global or product-scoped; there is no per-document override.
      </Callout>
    </div>
  );
}
