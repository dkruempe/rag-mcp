import { useState } from "react";
import type { FormEvent } from "react";
import { Navigate, useLocation, useNavigate } from "react-router-dom";
import { useAuth } from "../../app/AuthProvider";
import { Button, Callout, Card, TextField } from "../../components/ui";

export function AdminLoginPage() {
  const { session, login, isAdmin } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [username, setUsername] = useState("admin");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const next = new URLSearchParams(location.search).get("next") ?? "/admin";
  if (isAdmin) {
    return <Navigate to={next} replace />;
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      await login(username, password);
      void navigate(next, { replace: true });
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "Sign-in failed.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="login-shell">
      <Card className="login-card">
        <div className="login-brand">
          <span className="brand-mark" aria-hidden="true">
            kb
          </span>
          <span className="login-brand-copy">
            <strong>Admin console</strong>
            <span>local knowledge base</span>
          </span>
        </div>
        <p className="eyebrow">Restricted area</p>
        <h1>Sign in</h1>
        {!session?.adminEnabled && (
          <Callout tone="warning" title="Admin is disabled">
            Set <code>KB_ADMIN_ENABLED=true</code> and a password to use the admin console.
          </Callout>
        )}
        {error && (
          <Callout tone="danger" title="Sign-in failed" live>
            {error}
          </Callout>
        )}
        <form
          className="stack"
          onSubmit={(event) => {
            void submit(event);
          }}
        >
          <TextField
            label="Username"
            name="username"
            autoComplete="username"
            value={username}
            onChange={(event) => setUsername(event.target.value)}
            required
            autoFocus
          />
          <TextField
            label="Password"
            name="password"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(event) => setPassword(event.target.value)}
            required
          />
          <Button type="submit" variant="primary" loading={busy} disabled={!session?.adminEnabled}>
            Sign in
          </Button>
        </form>
        <p className="field-hint">
          Session authentication and CSRF remain server-side. Repeated failures are rate-limited.
        </p>
      </Card>
    </div>
  );
}
