import { describe, expect, it, vi } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Button } from "../../src/components/ui/Button";

describe("Button", () => {
  it("renders the accessible label and handles clicks", async () => {
    const onClick = vi.fn();
    render(<Button onClick={onClick}>Save source</Button>);

    await userEvent.click(screen.getByRole("button", { name: "Save source" }));

    expect(onClick).toHaveBeenCalledOnce();
  });

  it("blocks interaction while loading", async () => {
    const onClick = vi.fn();
    render(
      <Button loading onClick={onClick}>
        Saving
      </Button>,
    );

    const button = screen.getByRole("button", { name: "Saving" });
    expect(button).toBeDisabled();
    expect(button).toHaveAttribute("aria-busy", "true");
    await userEvent.click(button);
    expect(onClick).not.toHaveBeenCalled();
  });
});
