import { beforeEach, describe, expect, it, vi } from "vitest";
import { act, fireEvent, render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { AdminJobsPage } from "../../src/features/admin/AdminJobsPage";
import { fetchJobHistory } from "../../src/api/admin";
import { usePolling } from "../../src/hooks/usePolling";
import type { JobHistoryData, JobHistoryItem } from "../../src/types/api";

vi.mock("../../src/api/admin", () => ({
  fetchJobHistory: vi.fn(),
  fetchJob: vi.fn(),
  cancelJob: vi.fn(),
  retryJob: vi.fn(),
}));

vi.mock("../../src/hooks/usePolling", () => ({
  usePolling: vi.fn(),
}));

function job(index: number, status = "completed"): JobHistoryItem {
  return {
    id: `job-${index}`,
    source: "admin",
    type: "INGEST",
    status,
    createdAt: "2026-12-01T00:00:00Z",
    startedAt: "2026-12-01T00:00:00Z",
    finishedAt: "2026-12-01T00:01:00Z",
    durationMs: 60_000,
    processed: 10,
    total: 10,
    percent: 100,
    unit: "docs",
    message: "Done",
    detail: null,
    executionId: null,
    retryOf: null,
  };
}

function history(items: JobHistoryItem[], total = items.length): JobHistoryData {
  return {
    items,
    total,
    limit: 25,
    offset: 0,
    statuses: ["running", "queued", "started", "completed", "failed"],
    types: ["ingest", "backup", "eval"],
  };
}

describe("AdminJobsPage", () => {
  beforeEach(() => {
    vi.mocked(fetchJobHistory).mockReset();
    vi.mocked(usePolling).mockReset();
  });

  it("keeps pagination reachable when the page-local filter hides every row", async () => {
    vi.mocked(fetchJobHistory).mockResolvedValue(history([job(1), job(2)], 60));

    render(
      <MemoryRouter>
        <AdminJobsPage />
      </MemoryRouter>,
    );

    await screen.findByRole("table");
    fireEvent.change(screen.getByLabelText("Filter this page"), { target: { value: "no-such" } });

    expect(screen.getByText("No job on this page matches the filter")).toBeInTheDocument();
    expect(screen.getByRole("navigation", { name: "Pagination" })).toBeInTheDocument();
    expect(screen.getByText("Page 1 of 3 · 60 jobs")).toBeInTheDocument();
  });

  it("treats started batch runs as active for polling", async () => {
    vi.mocked(fetchJobHistory).mockResolvedValue(history([job(1, "started")]));

    render(
      <MemoryRouter>
        <AdminJobsPage />
      </MemoryRouter>,
    );

    await screen.findByRole("table");
    expect(usePolling).toHaveBeenCalledWith(true, expect.any(Function));
  });

  it("keeps the loaded table visible when a refresh fails", async () => {
    vi.mocked(fetchJobHistory)
      .mockResolvedValueOnce(history([job(1, "started")], 60))
      .mockRejectedValueOnce(new Error("backend offline"));

    render(
      <MemoryRouter>
        <AdminJobsPage />
      </MemoryRouter>,
    );

    await screen.findByRole("table");
    const reload = vi.mocked(usePolling).mock.calls.at(-1)?.[1];
    expect(reload).toEqual(expect.any(Function));
    act(() => reload?.());

    await waitFor(() => expect(screen.getByText("backend offline")).toBeInTheDocument());
    expect(screen.getByRole("table")).toBeInTheDocument();
    expect(screen.queryByText("Jobs unavailable")).not.toBeInTheDocument();
  });
});
