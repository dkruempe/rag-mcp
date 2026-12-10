import { describe, expect, it, vi } from "vitest";
import { act, renderHook } from "@testing-library/react";
import { useDebouncedValue } from "../../src/hooks/useDebouncedValue";

describe("useDebouncedValue", () => {
  it("only publishes the latest value after the delay", () => {
    vi.useFakeTimers();
    const { result, rerender } = renderHook(({ value }) => useDebouncedValue(value, 200), {
      initialProps: { value: "s" },
    });

    rerender({ value: "spring" });
    expect(result.current).toBe("s");

    act(() => {
      vi.advanceTimersByTime(199);
    });
    expect(result.current).toBe("s");

    act(() => {
      vi.advanceTimersByTime(1);
    });
    expect(result.current).toBe("spring");
    vi.useRealTimers();
  });
});
