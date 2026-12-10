import { describe, expect, it } from "vitest";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { TextField } from "../../src/components/ui/TextField";

describe("TextField", () => {
  it("connects label, hint and error to the input", () => {
    render(
      <TextField
        label="Display name"
        hint="At least three characters."
        error="Enter a longer name."
        required
      />,
    );

    const input = screen.getByLabelText(/Display name/);
    expect(input).toBeRequired();
    expect(input).toHaveAttribute("aria-invalid", "true");
    expect(input).toHaveAccessibleDescription("At least three characters. Enter a longer name.");
  });

  it("accepts typed input", async () => {
    render(<TextField label="Query" />);
    const input = screen.getByRole("textbox", { name: "Query" });
    await userEvent.type(input, "Spring Batch");
    expect(input).toHaveValue("Spring Batch");
  });
});
