import type { ReactNode } from "react";
import { Link, Navigate, useLocation } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import { AppShell } from "../components/layout/AppShell";
import { LoadingState } from "../components/ui";

export function RequireAdmin({ children }: { children: ReactNode }) {
  const { session, loading, isAdmin } = useAuth();
  const location = useLocation();

  if (loading) {
    return (
      <AppShell>
        <LoadingState label="Checking admin session…" />
      </AppShell>
    );
  }
  if (!session?.adminEnabled) {
    return (
      <AppShell>
        <div className="stack">
          <header className="page-head">
            <div>
              <p className="eyebrow">Administration</p>
              <h1>Administration is disabled on this instance</h1>
              <p className="lead">
                You are seeing this because this installation runs without an admin console. Nothing
                is broken, and the read-only knowledge base is fully available.
              </p>
            </div>
          </header>
          <section className="card" aria-labelledby="admin-disabled-reason">
            <h2 id="admin-disabled-reason">What this means</h2>
            <p>
              Searching, reading, citations, documents and status diagnostics work without an
              account. Ingestion, backups, imports and quality evaluation are operator tasks and are
              turned off here.
            </p>
            <p className="field-hint">
              Operators can enable the console with <code>KB_ADMIN_ENABLED=true</code> and a
              password in the server environment, then restart the process.
            </p>
            <div className="cluster">
              <Link className="button primary" to="/">
                Back to dashboard
              </Link>
              <Link className="button secondary" to="/search">
                Search the knowledge base
              </Link>
              <Link className="button ghost" to="/status">
                System diagnostics
              </Link>
            </div>
          </section>
        </div>
      </AppShell>
    );
  }
  if (!isAdmin) {
    return <Navigate to={`/admin/login?next=${encodeURIComponent(location.pathname)}`} replace />;
  }
  return <>{children}</>;
}
