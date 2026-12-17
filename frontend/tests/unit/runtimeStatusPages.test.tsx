import { beforeEach, describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { DashboardPage } from "../../src/features/dashboard/DashboardPage";
import { StatusPage } from "../../src/features/status/StatusPage";
import { fetchDashboard, fetchIngestProgress, fetchStatus } from "../../src/api/public";
import type { DashboardData, StatusData } from "../../src/types/api";

vi.mock("../../src/api/public", () => ({
  fetchDashboard: vi.fn(),
  fetchIngestProgress: vi.fn(),
  fetchStatus: vi.fn(),
}));

const capturedAt = "2026-12-01T00:00:00Z";

function statusData(status: "READY" | "DEGRADED" | "DOWN", stale: boolean): StatusData {
  return {
    status: {
      status,
      reasons: status === "DOWN" ? ["Derby is locked"] : [],
      nextStep: status === "DOWN" ? "Stop the other process." : "None.",
      details: { lucene_docs: 10, derby_docs: 10 },
    },
    stats: null,
    statsError: null,
    capturedAt,
    stale,
  };
}

function dashboardData(overrides: Partial<DashboardData> = {}): DashboardData {
  return {
    status: {
      status: "READY",
      reasons: [],
      nextStep: "None.",
      details: {},
    },
    stats: null,
    statsError: null,
    jobs: [],
    jobsError: null,
    progress: null,
    adminEnabled: true,
    capturedAt,
    stale: true,
    backup: {
      available: false,
      newest: null,
      ageDays: null,
      stale: false,
      bundles: 0,
      problem: "No backup yet.",
    },
    health: null,
    retention: null,
    failedJobs: [
      {
        id: "job-9",
        source: "admin",
        type: "INGEST",
        status: "FAILED",
        createdAt: capturedAt,
        startedAt: capturedAt,
        finishedAt: capturedAt,
        durationMs: 1000,
        processed: 1,
        total: 1,
        percent: 100,
        unit: "docs",
        message: "boom",
        detail: null,
      },
    ],
    runningJobs: [],
    ...overrides,
  };
}

describe("runtime status pages", () => {
  beforeEach(() => {
    vi.mocked(fetchStatus).mockReset();
    vi.mocked(fetchDashboard).mockReset();
    vi.mocked(fetchIngestProgress).mockReset();
    vi.mocked(fetchIngestProgress).mockResolvedValue(null);
  });

  it("shows DOWN reasons visibly and explains stale counts on the status page", async () => {
    vi.mocked(fetchStatus).mockResolvedValue(statusData("DOWN", true));

    render(
      <MemoryRouter>
        <StatusPage />
      </MemoryRouter>,
    );

    expect(await screen.findByRole("heading", { name: "Runtime is down" })).toBeInTheDocument();
    expect(screen.getByText("Derby is locked")).toBeInTheDocument();
    expect(screen.getByText(/cached snapshot; the runtime status above is current/)).toBeVisible();

    fireEvent.change(screen.getByLabelText("Filter details"), { target: { value: "lucene" } });
    expect(screen.getByText(/1 of 2 detail values match/)).toBeInTheDocument();
  });

  it("shows stale count context and links failed jobs from the dashboard", async () => {
    vi.mocked(fetchDashboard).mockResolvedValue(dashboardData());

    render(
      <MemoryRouter>
        <DashboardPage />
      </MemoryRouter>,
    );

    expect(
      await screen.findByText(/cached snapshot; the runtime status above is current/),
    ).toBeVisible();
    expect(screen.getByRole("link", { name: "INGEST" })).toHaveAttribute(
      "href",
      "/admin/jobs/job-9",
    );
  });
});
