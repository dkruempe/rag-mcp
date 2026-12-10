import type { ReactNode } from "react";
import { Navigate, useLocation } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import { Callout, EmptyState, LoadingState } from "../components/ui";

export function RequireAdmin({ children }: { children: ReactNode }) {
  const { session, loading, isAdmin } = useAuth();
  const location = useLocation();

  if (loading) {
    return <LoadingState label="Checking admin session…" />;
  }
  if (!session?.adminEnabled) {
    return (
      <EmptyState title="Admin console is disabled">
        Set <code>KB_ADMIN_ENABLED=true</code> and a password to enable administration.
      </EmptyState>
    );
  }
  if (!isAdmin) {
    return <Navigate to={`/admin/login?next=${encodeURIComponent(location.pathname)}`} replace />;
  }
  return <>{children}</>;
}

export function AdminDisabledNotice() {
  return (
    <Callout tone="warning" title="Admin console is disabled">
      This instance runs without an admin UI. Set <code>KB_ADMIN_ENABLED=true</code> and a password
      to enable it.
    </Callout>
  );
}
