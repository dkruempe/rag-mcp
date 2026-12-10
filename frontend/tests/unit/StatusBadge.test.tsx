import { describe, expect, it } from "vitest";
import { render, screen } from "@testing-library/react";
import { StatusBadge, toneForStatus } from "../../src/components/ui/StatusBadge";

describe("StatusBadge", () => {
  it("maps runtime states to tones", () => {
    expect(toneForStatus("READY")).toBe("success");
    expect(toneForStatus("degraded")).toBe("warning");
    expect(toneForStatus("FAILED")).toBe("danger");
    expect(toneForStatus("PENDING")).toBe("warning");
    expect(toneForStatus("something-else")).toBe("neutral");
  });

  it("keeps the status readable without color", () => {
    render(<StatusBadge status="DEGRADED" />);
    expect(screen.getByText("DEGRADED")).toBeVisible();
  });
});
