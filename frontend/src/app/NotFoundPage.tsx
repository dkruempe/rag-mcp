import { Link } from "react-router-dom";
import { EmptyState } from "../components/ui";

export function NotFoundPage() {
  return (
    <EmptyState
      title="Page not found"
      action={
        <Link className="button primary" to="/">
          Back to dashboard
        </Link>
      }
    >
      The address does not match a page in this knowledge base.
    </EmptyState>
  );
}
