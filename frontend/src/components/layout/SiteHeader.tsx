import { useEffect, useRef, useState } from "react";
import { NavLink, useLocation } from "react-router-dom";
import { useAuth } from "../../app/AuthProvider";
import { useTheme } from "../../hooks/useTheme";

const NAV = [
  { to: "/", label: "Dashboard", end: true },
  { to: "/search", label: "Search", end: false },
  { to: "/documents", label: "Documents", end: false },
  { to: "/status", label: "Status", end: false },
] as const;

export function SiteHeader() {
  const [open, setOpen] = useState(false);
  const { session } = useAuth();
  const { theme, toggle } = useTheme();
  const adminEnabled = session?.adminEnabled ?? false;
  const location = useLocation();
  const toggleRef = useRef<HTMLButtonElement>(null);
  const navRef = useRef<HTMLElement>(null);

  useEffect(() => {
    // eslint-disable-next-line react-hooks/set-state-in-effect -- close the panel on navigation
    setOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (!open) {
      return;
    }
    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setOpen(false);
        toggleRef.current?.focus();
      }
    }
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [open]);

  useEffect(() => {
    if (open) {
      navRef.current?.querySelector<HTMLAnchorElement>("a")?.focus();
    }
  }, [open]);

  const nextTheme = theme === "system" ? "dark" : theme === "dark" ? "light" : "system";

  return (
    <header className="site-header">
      <div className="header-inner">
        <NavLink className="brand" to="/">
          <span className="brand-mark" aria-hidden="true">
            kb
          </span>
          <span className="brand-text">
            <span className="brand-name">kb</span>
            <span className="brand-tag">local knowledge base</span>
          </span>
        </NavLink>
        <nav
          id="site-nav"
          ref={navRef}
          className={`site-nav${open ? " is-open" : ""}`}
          aria-label="Main"
        >
          {NAV.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              className={({ isActive }) => `nav-link${isActive ? " is-active" : ""}`}
              onClick={() => setOpen(false)}
            >
              {item.label}
            </NavLink>
          ))}
          {adminEnabled && (
            <NavLink
              to="/admin"
              className={({ isActive }) => `nav-link${isActive ? " is-active" : ""}`}
              onClick={() => setOpen(false)}
            >
              Admin
            </NavLink>
          )}
        </nav>
        <div className="header-actions">
          <button
            className="icon-button"
            type="button"
            onClick={toggle}
            aria-label={`Switch color theme (current: ${theme}, next: ${nextTheme})`}
            title={`Theme: ${theme}. Switch to ${nextTheme}.`}
          >
            <span aria-hidden="true">{theme === "dark" ? "☀" : "☾"}</span>
          </button>
          <button
            ref={toggleRef}
            className="nav-toggle"
            type="button"
            aria-expanded={open}
            aria-controls="site-nav"
            aria-label={open ? "Close navigation" : "Open navigation"}
            onClick={() => setOpen((value) => !value)}
          >
            <span className="nav-toggle-box" aria-hidden="true" />
            <span className="visually-hidden">Toggle navigation</span>
          </button>
        </div>
      </div>
    </header>
  );
}
