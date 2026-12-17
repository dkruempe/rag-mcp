import { describe, expect, it } from "vitest";
import { act, renderHook, waitFor } from "@testing-library/react";
import { ApiError } from "../../src/api/client";
import { useApi } from "../../src/hooks/useApi";

describe("useApi", () => {
  it("retains previous data when a reload fails and updates it on the next success", async () => {
    let attempt = 0;
    const load = () => {
      attempt += 1;
      if (attempt === 1) {
        return Promise.resolve({ value: 1 });
      }
      if (attempt === 2) {
        return Promise.reject(new ApiError(503, "unavailable", "Temporary outage"));
      }
      return Promise.resolve({ value: 2 });
    };

    const { result } = renderHook(() => useApi("retain-data", load));

    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.data).toEqual({ value: 1 });

    act(() => result.current.reload());
    await waitFor(() => expect(result.current.error).toBe("Temporary outage"));
    expect(result.current.data).toEqual({ value: 1 });
    expect(result.current.errorCode).toBe("unavailable");

    act(() => result.current.reload());
    await waitFor(() => expect(result.current.data).toEqual({ value: 2 }));
    expect(result.current.error).toBeNull();
    expect(result.current.errorCode).toBeNull();
  });

  it("keeps data null when the initial load fails", async () => {
    const load = () => Promise.reject(new ApiError(500, "failed", "Initial failure"));

    const { result } = renderHook(() => useApi("initial-failure", load));

    await waitFor(() => expect(result.current.error).toBe("Initial failure"));
    expect(result.current.data).toBeNull();
    expect(result.current.errorCode).toBe("failed");
  });
});
