import { describe, expect, it } from "vitest";
import { render } from "@testing-library/react";
import axe from "axe-core";
import { Button } from "../../src/components/ui/Button";
import { TextField } from "../../src/components/ui/TextField";

describe("accessibility", () => {
  it("has no axe violations in a representative form", async () => {
    const { container } = render(
      <main>
        <h1>Source settings</h1>
        <form>
          <TextField label="Display name" hint="Shown in the source list." required />
          <Button type="submit" variant="primary">
            Save
          </Button>
        </form>
      </main>,
    );

    // jsdom has no layout or canvas, so axe cannot measure color contrast here.
    // Contrast is checked in the real browser by the Playwright accessibility spec.
    const results = await axe.run(container, {
      rules: { "color-contrast": { enabled: false } },
    });
    expect(results.violations).toEqual([]);
  });
});
