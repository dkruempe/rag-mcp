import { afterEach, describe, expect, it, vi } from "vitest";
import { ApiError, apiGet, apiText, clearApiCache, setCsrf } from "../../src/api/client";

async function rejection(promise: Promise<unknown>): Promise<ApiError> {
  try {
    await promise;
  } catch (error) {
    if (error instanceof ApiError) {
      return error;
    }
    throw error;
  }
  throw new Error("Expected the request to reject");
}

function jsonResponse(body: string, status: number): Response {
  return new Response(body, {
    status,
    headers: { "content-type": "application/json" },
  });
}

describe("api client", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    clearApiCache();
  });

  it("ignores an empty JSON error body and uses the status fallback", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(jsonResponse("", 500)));

    const error = await rejection(apiGet("/api/dashboard"));

    expect(error.status).toBe(500);
    expect(error.code).toBe("request_failed");
    expect(error.message).toBe("Request failed (500)");
    expect(error.message).not.toMatch(/SyntaxError|Unexpected end/i);
  });

  it("ignores invalid JSON in an error body instead of leaking SyntaxError", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(jsonResponse("{not json", 502)));

    const error = await rejection(apiGet("/api/dashboard"));

    expect(error.status).toBe(502);
    expect(error.code).toBe("request_failed");
    expect(error.message).toBe("Request failed (502)");
    expect(error.message).not.toMatch(/SyntaxError|JSON/i);
  });

  it("does not leak SyntaxError when a successful response contains invalid JSON", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(jsonResponse("{broken", 200)));

    const error = await rejection(apiGet("/api/dashboard"));

    expect(error.status).toBe(200);
    expect(error.code).toBe("invalid_response");
    expect(error.message).toContain("unreadable response");
    expect(error.message).not.toMatch(/SyntaxError|JSON/i);
  });

  it("uses the valid error envelope code and message", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        jsonResponse(
          JSON.stringify({
            error: "invalid_query",
            message: "Remove the lone Boolean operator and retry.",
          }),
          400,
        ),
      ),
    );

    const error = await rejection(apiGet("/api/search?q=AND"));

    expect(error.status).toBe(400);
    expect(error.code).toBe("invalid_query");
    expect(error.message).toBe("Remove the lone Boolean operator and retry.");
  });

  it("parses a JSON error envelope for apiText", async () => {
    setCsrf({ token: "test-token", headerName: "X-CSRF-TOKEN", parameterName: "_csrf" });
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        jsonResponse(
          JSON.stringify({
            error: "eval_not_found",
            message: "Evaluation report not found.",
          }),
          404,
        ),
      ),
    );

    const error = await rejection(apiText("/api/admin/evals/missing/report"));

    expect(error.status).toBe(404);
    expect(error.code).toBe("eval_not_found");
    expect(error.message).toBe("Evaluation report not found.");
  });

  it("parses a JSON error envelope when apiText receives a plain-text content type", async () => {
    setCsrf({ token: "test-token", headerName: "X-CSRF-TOKEN", parameterName: "_csrf" });
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(
        new Response(JSON.stringify({ error: "eval_missing", message: "Report is missing." }), {
          status: 404,
          headers: { "content-type": "text/plain" },
        }),
      ),
    );

    const error = await rejection(apiText("/api/admin/evals/missing/report"));

    expect(error.status).toBe(404);
    expect(error.code).toBe("eval_missing");
    expect(error.message).toBe("Report is missing.");
  });

  it("gives actionable fallback messages for 401, 403 and 409", async () => {
    const cases: Array<[number, RegExp]> = [
      [401, /sign in again/i],
      [403, /permission|security token/i],
      [409, /conflicts with the current state/i],
    ];
    for (const [status, pattern] of cases) {
      vi.stubGlobal(
        "fetch",
        vi
          .fn()
          .mockResolvedValue(
            new Response("", { status, headers: { "content-type": "text/plain" } }),
          ),
      );

      const error = await rejection(apiGet("/api/admin/settings"));

      expect(error.status).toBe(status);
      expect(error.code).toBe("request_failed");
      expect(error.message).toMatch(pattern);
    }
  });

  it("keeps the server error code while adding a fallback message for 403/409", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(jsonResponse(JSON.stringify({ error: "csrf_invalid" }), 403)),
    );

    const error = await rejection(apiGet("/api/admin/settings"));

    expect(error.status).toBe(403);
    expect(error.code).toBe("csrf_invalid");
    expect(error.message).toMatch(/permission|security token/i);
  });

  it("returns parsed JSON for successful JSON responses", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(jsonResponse(JSON.stringify({ ok: true }), 200)),
    );

    await expect(apiGet<{ ok: boolean }>("/api/dashboard")).resolves.toEqual({ ok: true });
  });
});
