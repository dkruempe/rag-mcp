import { useState } from "react";
import type { ReactNode } from "react";
import { NavLink, useNavigate } from "react-router-dom";
import { useAuth } from "../../app/AuthProvider";
import { SiteHeader } from "./SiteHeader";

const GROUPS = [
  {
    label: "Operate",
    items: [
      { to: "/admin", label: "Overview", end: true },
      { to: "/admin/jobs", label: "Jobs", end: false },
      { to: "/admin/sources", label: "Sources", end: false },
      { to: "/admin/documents", label: "Documents", end: false },
    ],
  },
  {
    label: "Data",
    items: [
      { to: "/admin/backups", label: "Backups", end: false },
      { to: "/admin/import", label: "Import", end: false },
    ],
  },
  {
    label: "Quality",
    items: [
      { to: "/admin/evals", label: "Evaluation Lab", end: false },
      { to: "/admin/ranking", label: "Ranking", end: false },
      { to: "/admin/optimizer", label: "Optimizer", end: false },
    ],
  },
  {
    label: "System",
    items: [{ to: "/admin/settings", label: "Settings", end: false }],
  },
] as const;

export function AdminShell({ children }: { children: ReactNode }) {
  const { session, logout } = useAuth();
  const navigate = useNavigate();
  const [navOpen, setNavOpen] = useState(false);

  function signOut() {
    void logout().then(() => navigate("/admin/login", { replace: true }));
  }

  return (
    <div className="page">
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <SiteHeader />
      <main id="main" className="page-main" tabIndex={-1}>
        <div className="admin-shell">
          <aside
            className={`admin-sidebar${navOpen ? " is-open" : ""}`}
            aria-label="Admin navigation"
          >
            <button
              className="admin-nav-toggle"
              type="button"
              aria-expanded={navOpen}
              aria-controls="admin-sidebar-body"
              onClick={() => setNavOpen((value) => !value)}
            >
              {navOpen ? "Hide admin menu" : "Show admin menu"}
            </button>
            <div className="admin-sidebar-body" id="admin-sidebar-body">
              <div>
                <p className="eyebrow">Administration</p>
                <p className="admin-sidebar-title">Admin console</p>
                <p className="admin-sidebar-note">
                  Mutating actions are audited and run one at a time.
                </p>
              </div>
              <nav className="admin-nav" aria-label="Admin sections">
                {GROUPS.map((group) => (
                  <div key={group.label}>
                    <p className="admin-nav-group">{group.label}</p>
                    {group.items.map((item) => (
                      <NavLink
                        key={item.to}
                        to={item.to}
                        end={item.end}
                        className={({ isActive }) =>
                          `admin-nav-link${isActive ? " is-active" : ""}`
                        }
                      >
                        {item.label}
                      </NavLink>
                    ))}
                  </div>
                ))}
              </nav>
              <div className="admin-sidebar-foot">
                <span>
                  Signed in as <strong>{session?.user ?? "admin"}</strong>
                </span>
                <button className="button-link" type="button" onClick={signOut}>
                  Sign out
                </button>
                <a className="button-link" href="/">
                  Back to knowledge base
                </a>
              </div>
            </div>
          </aside>
          <div className="admin-content">{children}</div>
        </div>
      </main>
      <footer className="site-footer">
        <div className="footer-inner">
          <p>kb · admin console</p>
          <p className="footer-note">Local session authentication, CSRF protected.</p>
        </div>
      </footer>
    </div>
  );
}
