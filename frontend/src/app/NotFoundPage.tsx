import { useLocation, useNavigate } from "react-router-dom";
import { Link } from "react-router-dom";
import { PageHeader } from "../components/layout/PageHeader";
import { Card } from "../components/ui";

/**
 * Designed 404 inside the application shell. The server forwards unknown
 * extension-less GETs to the SPA and keeps the 404 status; this page supplies
 * the missing orientation (why am I here, how do I get back, how do I search).
 */
export function NotFoundPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const target = `${location.pathname}${location.search}`;

  return (
    <div className="stack">
      <PageHeader
        eyebrow="Error 404"
        title="This page does not exist"
        lead="The address does not match a page in this knowledge base. It may be an old link, a typo, or a document that is no longer active."
        actions={
          <>
            <Link className="button primary" to="/">
              Back to dashboard
            </Link>
            <Link className="button secondary" to="/documents">
              Browse documents
            </Link>
          </>
        }
      />

      <Card title="Search instead" description="Enter a normal question or a document title.">
        <form
          className="search-bar"
          role="search"
          onSubmit={(event) => {
            event.preventDefault();
            const value = new FormData(event.currentTarget).get("q");
            const query = typeof value === "string" ? value.trim() : "";
            void navigate(query ? `/search?q=${encodeURIComponent(query)}` : "/search");
          }}
        >
          <label className="visually-hidden" htmlFor="notfound-q">
            Search the knowledge base
          </label>
          <input
            id="notfound-q"
            className="search-input"
            type="search"
            name="q"
            placeholder="e.g. How do I start a DB2 subsystem?"
          />
          <button className="button primary" type="submit">
            Search
          </button>
        </form>
        <p className="field-hint">
          Requested address: <code>{target}</code>
        </p>
      </Card>

      <Card title="Where you can go">
        <ul className="link-list">
          <li>
            <Link to="/">Dashboard</Link> – runtime, corpus size and recent ingestion.
          </li>
          <li>
            <Link to="/search">Search</Link> – cited passages with answerability.
          </li>
          <li>
            <Link to="/documents">Documents</Link> – browse or search the corpus by title.
          </li>
          <li>
            <Link to="/status">Status</Link> – diagnostics when the application looks wrong.
          </li>
        </ul>
      </Card>
    </div>
  );
}
