import type { ReactNode } from "react";
import { Link } from "react-router-dom";
import { SiteHeader } from "./SiteHeader";

export function AppShell({ children }: { children: ReactNode }) {
  return (
    <div className="page">
      <a className="skip-link" href="#main">
        Skip to content
      </a>
      <SiteHeader />
      <main id="main" className="page-main" tabIndex={-1}>
        {children}
      </main>
      <footer className="site-footer">
        <div className="footer-inner">
          <p>
            kb · local knowledge base · <Link to="/help">Help</Link>
          </p>
          <p className="footer-note">
            One local Spring Boot process. Data stays in your KB_HOME; the UI is a static React
            bundle served by the same JVM.
          </p>
        </div>
      </footer>
    </div>
  );
}
