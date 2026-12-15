import { Button } from "../ui";

/**
 * Shared paging control. Previous/Next alone are unusable at 241 pages, so the
 * control also offers first/last and a direct page jump for large result sets.
 */
export function Pagination({
  page,
  pageSize,
  total,
  onPage,
  unit = "entries",
}: {
  page: number;
  pageSize: number;
  total: number;
  onPage: (page: number) => void;
  unit?: string;
}) {
  const pages = Math.max(1, Math.ceil(total / pageSize));
  const current = Math.max(1, Math.min(page, pages));

  return (
    <nav className="pagination" aria-label="Pagination">
      <div className="pagination-controls">
        <Button size="sm" disabled={current <= 1} onClick={() => onPage(1)}>
          First
        </Button>
        <Button size="sm" disabled={current <= 1} onClick={() => onPage(current - 1)}>
          Previous
        </Button>
        <Button size="sm" disabled={current >= pages} onClick={() => onPage(current + 1)}>
          Next
        </Button>
        <Button size="sm" disabled={current >= pages} onClick={() => onPage(pages)}>
          Last
        </Button>
      </div>
      <p className="pagination-status" aria-live="polite">
        Page {current} of {pages} · {total.toLocaleString()} {unit}
      </p>
      {pages > 7 && (
        <form
          className="pagination-jump"
          onSubmit={(event) => {
            event.preventDefault();
            const value = Number(new FormData(event.currentTarget).get("page"));
            if (Number.isFinite(value)) {
              onPage(Math.max(1, Math.min(pages, Math.trunc(value))));
            }
          }}
        >
          <label className="visually-hidden" htmlFor="pagination-jump">
            Go to page
          </label>
          <input
            id="pagination-jump"
            className="control pagination-input"
            type="number"
            name="page"
            min={1}
            max={pages}
            key={current}
            defaultValue={current}
          />
          <Button size="sm" type="submit">
            Go to page
          </Button>
        </form>
      )}
    </nav>
  );
}
