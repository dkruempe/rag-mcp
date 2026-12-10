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
          { label: "Database URL", value: <code>{settings.data.dbUrl}</code> },
          { label: "Index path", value: <code>{settings.data.indexPath}</code> },
          { label: "Embedding model", value: settings.data.embeddingModel },
          { label: "Admin enabled", value: settings.data.adminEnabled ? "yes" : "no" },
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
          { label: "RRF BM25 weight", value: String(settings.data.rrfBm25Weight) },
          { label: "RRF vector weight", value: String(settings.data.rrfVectorWeight) },
          { label: "Table boost", value: String(settings.data.tableBoost) },
          {
            label: "Table boost products",
            value: settings.data.tableBoostProducts.length
              ? settings.data.tableBoostProducts.join(", ")
              : "all",
          },
          {
            label: "Table branch",
            value: settings.data.tableBranchEnabled ? "enabled" : "off",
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
