import { describe, expect, it } from "vitest";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router-dom";
import { HelpPage } from "../../src/features/help/HelpPage";

describe("HelpPage", () => {
  it("explains negative answerability statuses and automatic scope", () => {
    const { container } = render(
      <MemoryRouter>
        <HelpPage />
      </MemoryRouter>,
    );

    expect(screen.getByText("Answerability statuses")).toBeInTheDocument();
    expect(screen.getByText("Automatic product scope")).toBeInTheDocument();
    expect(screen.getByText("Partial evidence (multi-product)")).toBeInTheDocument();
    expect(container.textContent).toContain("Only");
    expect(container.textContent).toContain("offset_exhausted");
    expect(container.textContent).toContain("conflicting_evidence");
    expect(container.textContent).toContain("scope reason");
    expect(container.textContent).toContain("Expanded query");
  });
});
