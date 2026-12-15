import { describe, expect, it, vi } from "vitest";
import { fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { Dialog } from "../../src/components/ui/Dialog";

describe("Dialog", () => {
  it("exposes an accessible name and description", () => {
    render(
      <Dialog open onDismiss={() => undefined} title="Confirm ingest" description="This runs now.">
        <p>Body</p>
      </Dialog>,
    );

    expect(screen.getByRole("dialog", { name: "Confirm ingest" })).toBeInTheDocument();
    expect(screen.getByText("This runs now.")).toBeInTheDocument();
  });

  it("dismisses on Escape and on the close button", async () => {
    const onDismiss = vi.fn();
    render(
      <Dialog open onDismiss={onDismiss} title="Confirm">
        <p>Body</p>
      </Dialog>,
    );

    const dialog = screen.getByRole("dialog");
    fireEvent(dialog, new Event("cancel", { cancelable: true }));
    expect(onDismiss).toHaveBeenCalledOnce();

    await userEvent.click(screen.getByRole("button", { name: "Close dialog" }));
    expect(onDismiss).toHaveBeenCalledTimes(2);
  });
});
