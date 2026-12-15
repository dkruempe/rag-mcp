import { expect, test } from "@playwright/test";
import type { Page } from "@playwright/test";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const PHRASE = "orion-vector-42";
const ADOC_PHRASE = "orion-adoc-77";

let fixtureDir = "";

test.beforeAll(() => {
  fixtureDir = mkdtempSync(join(tmpdir(), "kb-e2e-docs-"));
  writeFileSync(
    join(fixtureDir, "guide.md"),
    `# E2E Guide\n\n## Quick start\n\nThe unique phrase is "${PHRASE}". It proves that the React reader receives the ingested Markdown source.\n`,
    "utf8",
  );
  writeFileSync(
    join(fixtureDir, "guide.adoc"),
    `= E2E AsciiDoc Guide\n\n== Source lines\n\nThe unique phrase is "${ADOC_PHRASE}".\n`,
    "utf8",
  );
});

test.afterAll(() => {
  if (fixtureDir) {
    rmSync(fixtureDir, { recursive: true, force: true });
  }
});

async function login(page: Page) {
  await page.goto("/admin/login");
  await page.getByLabel("Username").fill("admin");
  await page.getByLabel("Password").fill("e2e-admin-password");
  await page.getByRole("button", { name: "Sign in" }).click();
  await expect(page).toHaveURL(/\/admin$/);
}

async function mutate<T>(page: Page, path: string, body: unknown): Promise<T> {
  return page.evaluate(
    async ({ path, body }) => {
      const csrf = (await (await fetch("/api/csrf")).json()) as {
        token: string;
        headerName: string;
      };
      const response = await fetch(path, {
        method: "POST",
        credentials: "same-origin",
        headers: {
          "Content-Type": "application/json",
          Accept: "application/json",
          [csrf.headerName]: csrf.token,
        },
        body: JSON.stringify(body),
      });
      if (!response.ok) {
        throw new Error(`${response.status}: ${await response.text()}`);
      }
      return (await response.json()) as T;
    },
    { path, body },
  );
}

test("admin can create a source, ingest it, search and read the document", async ({
  page,
}, testInfo) => {
  await login(page);

  const source = await mutate<{ id: number; name: string }>(page, "/api/admin/sources", {
    id: null,
    kind: "DOC_DIR",
    name: `e2e-source-${Date.now()}`,
    baseUri: fixtureDir,
    licenseTag: "TEST",
    product: "e2e",
    version: "1",
    lang: "en",
    recursive: true,
    configJson: "{}",
    enabled: true,
  });
  expect(source.id).toBeGreaterThan(0);

  const job = await mutate<{ id: string }>(page, `/api/admin/sources/${source.id}/ingest`, {
    fullRescan: false,
  });
  await expect
    .poll(
      async () =>
        page.evaluate(async (id) => {
          const response = await fetch(`/api/admin/jobs/${id}`);
          return ((await response.json()) as { status: string }).status;
        }, job.id),
      { timeout: 120_000, intervals: [1_000] },
    )
    .toBe("COMPLETED");

  await page.goto(`/search?q=${PHRASE}&mode=keyword`);
  await expect(page.getByRole("heading", { name: "Search the knowledge base" })).toBeVisible();
  await expect(page.getByText(PHRASE).first()).toBeVisible();

  await page.goto(`/search?q=${ADOC_PHRASE}&mode=keyword`);
  const original = page.getByRole("link", { name: /Open source at line/ }).first();
  await expect(original).toBeVisible();
  await expect(original).toHaveAttribute("href", /\/document\/\d+\/source\?line=\d+/);

  await page.goto(`/search?q=${PHRASE}&mode=keyword`);
  await page.getByRole("link", { name: "Open document" }).first().click();
  await expect(page.getByRole("heading", { name: "E2E Guide", exact: true })).toBeVisible();
  await expect(page.getByText(PHRASE).first()).toBeVisible();

  await page.getByRole("link", { name: "Original source" }).click();
  await expect(page.getByRole("heading", { name: "E2E Guide", exact: true })).toBeVisible();
  await expect(page.getByText(PHRASE).first()).toBeVisible();
  await page.screenshot({ path: testInfo.outputPath("source-viewer.png"), fullPage: true });
});

test("admin pages render and CSRF blocks a mutation without a token", async ({ page }) => {
  await login(page);

  for (const [path, heading] of [
    ["/admin/backups", "Backups"],
    ["/admin/import", "Import"],
    ["/admin/evals", "Evaluation Lab"],
    ["/admin/settings", "Settings"],
  ] as const) {
    await page.goto(path);
    await expect(page.getByRole("heading", { level: 1 })).toContainText(heading);
  }

  const status = await page.evaluate(async () => {
    const response = await fetch("/api/admin/sources", {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({
        id: null,
        kind: "DOC_DIR",
        name: "csrf-should-fail",
        baseUri: "/tmp",
        licenseTag: "TEST",
        product: "",
        version: "",
        lang: "en",
        recursive: true,
        configJson: "{}",
        enabled: true,
      }),
    });
    return response.status;
  });
  expect(status).toBe(403);
});

test("admin creates a source through the React form", async ({ page }) => {
  await login(page);
  await page.goto("/admin/sources/new");
  const name = `ui-source-${Date.now()}`;
  await page.getByLabel("Kind").selectOption("DOC_DIR");
  await page.getByLabel("Name", { exact: true }).fill(name);
  await page.getByLabel("Base URI / path").fill(fixtureDir);
  await page.getByLabel("License tag").fill("TEST");
  await page.getByRole("button", { name: "Save source" }).click();
  await expect(page.getByRole("heading", { name: `Edit ${name}` })).toBeVisible();
});

async function waitForJob(page: Page, id: string) {
  await expect
    .poll(
      async () =>
        page.evaluate(async (jobId) => {
          const response = await fetch(`/api/admin/jobs/${jobId}`);
          return ((await response.json()) as { status: string }).status;
        }, id),
      { timeout: 120_000, intervals: [1_000] },
    )
    .toMatch(/COMPLETED|FAILED/);
  return page.evaluate(async (jobId) => {
    const response = await fetch(`/api/admin/jobs/${jobId}`);
    return (await response.json()) as { id: string; status: string; message: string };
  }, id);
}

test("admin creates and verifies a backup", async ({ page }) => {
  await login(page);
  const job = await mutate<{ id: string }>(page, "/api/admin/backups", {});
  const finished = await waitForJob(page, job.id);
  expect(finished.status).toBe("COMPLETED");

  const backups = await page.evaluate(async () => {
    const response = await fetch("/api/admin/backups");
    return (await response.json()) as Array<{ name: string; valid: boolean }>;
  });
  expect(backups.length).toBeGreaterThan(0);
  const name = backups[0].name;
  const verified = await mutate<{ message: string }>(
    page,
    `/api/admin/backups/${encodeURIComponent(name)}/verify`,
    {},
  );
  expect(verified.message).toContain("Backup");
});

test("admin runs an evaluation and reads the report", async ({ page }) => {
  await login(page);
  const job = await mutate<{ id: string }>(page, "/api/admin/evals", {
    file: "questions.yaml",
    mode: "keyword",
    topK: 5,
    diagnostics: false,
  });
  const finished = await waitForJob(page, job.id);
  expect(finished.status).toBe("COMPLETED");

  const runName = `admin-${job.id}`;
  const report = await page.evaluate(async (name) => {
    const response = await fetch(`/api/admin/evals/${encodeURIComponent(name)}/report.json`);
    return { status: response.status, body: (await response.json()) as Record<string, unknown> };
  }, runName);
  expect(report.status).toBe(200);
  expect(report.body).toHaveProperty("recallAtK");
});

test("ingest wizard tests, previews and starts an ingestion", async ({ page }) => {
  await login(page);
  const name = `wizard-source-${Date.now()}`;
  await mutate(page, "/api/admin/sources", {
    id: null,
    kind: "DOC_DIR",
    name,
    baseUri: fixtureDir,
    licenseTag: "TEST",
    product: "e2e",
    version: "1",
    lang: "en",
    recursive: true,
    configJson: "{}",
    enabled: true,
  });

  await page.goto("/admin/sources");
  const row = page.getByRole("row", { name: new RegExp(name) });
  await row.getByRole("button", { name: "Ingest" }).click();
  const dialog = page.getByRole("dialog", { name: /Ingest source/ });
  await expect(dialog).toBeVisible();
  await dialog.getByRole("button", { name: "Test source" }).click();
  await expect(dialog.getByText("COMPLETED")).toBeVisible({ timeout: 60_000 });
  await dialog.getByRole("button", { name: "Run preview" }).click();
  await expect(dialog.getByText("COMPLETED")).toBeVisible({ timeout: 60_000 });
  await dialog.getByRole("button", { name: "Continue" }).click();
  await dialog.getByRole("button", { name: "Start ingest" }).click();
  await expect(page).toHaveURL(/\/admin\/jobs\//);
  await expect(page.getByRole("heading", { name: "INGEST" })).toBeVisible();
});

test("import page rejects a non-backup upload without leaking internals", async ({ page }) => {
  await login(page);
  await page.goto("/admin/import");
  await page.setInputFiles('input[type="file"]', {
    name: "not-a-backup.txt",
    mimeType: "text/plain",
    buffer: Buffer.from("not a zip"),
  });
  await page.getByRole("button", { name: "Upload" }).click();
  await expect(page.getByText(/ZIP|backup|failed|could not/i).first()).toBeVisible();
});

test("eval set editor creates and deletes a set through the UI", async ({ page }) => {
  await login(page);
  await page.goto("/admin/evals");
  const name = `ui-set-${Date.now()}.yaml`;
  await page.getByRole("button", { name: "New eval set" }).click();
  const dialog = page.getByRole("dialog", { name: "Edit eval set" });
  await expect(dialog).toBeVisible();

  await dialog.getByLabel("File name").fill(name);
  await dialog.getByLabel("Question 1 question").fill("What is a chunk?");
  await dialog.getByRole("button", { name: "Add question" }).click();
  await expect(dialog.getByLabel("Question 2 question")).toBeVisible();
  await dialog.getByRole("button", { name: "Save set" }).click();
  await expect(page.getByText("Eval set saved and validated.")).toBeVisible();

  const row = page.getByRole("row", { name: new RegExp(name) }).filter({ hasText: "Edit YAML" });
  await expect(row).toBeVisible();

  const renamed = `renamed-${name}`;
  await row.getByRole("button", { name: "Edit YAML" }).click();
  const edit = page.getByRole("dialog", { name: "Edit eval set" });
  await edit.getByLabel("File name").fill(renamed);
  await edit.getByRole("button", { name: "Save set" }).click();
  await expect(page.getByText("Eval set saved and validated.")).toBeVisible();
  await expect(page.getByRole("row", { name: new RegExp(`^${name}`) })).toHaveCount(0);
  const renamedRow = page
    .getByRole("row", { name: new RegExp(`^${renamed}`) })
    .filter({ hasText: "Edit YAML" });
  await expect(renamedRow).toBeVisible();

  await renamedRow.getByRole("button", { name: "Delete" }).click();
  const confirm = page.getByRole("dialog", { name: "Delete eval set?" });
  await confirm.getByRole("button", { name: "Delete" }).click();
  await expect(page.getByText("Eval set deleted.")).toBeVisible();
  await expect(page.getByRole("row", { name: new RegExp(`^${renamed}`) })).toHaveCount(0);
});

test("dashboard shows live quality metrics", async ({ page }) => {
  await page.goto("/");
  await expect(page.getByRole("heading", { name: "Quality and operations" })).toBeVisible();
  await expect(page.getByText("Zero-hit rate")).toBeVisible();
});

test("eval lab starts the selected question set from the form", async ({ page }) => {
  await login(page);
  await page.goto("/admin/evals");
  await expect(page.getByRole("combobox", { name: "Eval set" })).toHaveValue("questions.yaml");
  await page.getByRole("button", { name: "Start job" }).click();
  await expect(page).toHaveURL(/\/admin\/jobs\//);
  await expect(page.getByRole("heading", { name: "EVAL", level: 1 })).toBeVisible();
  const id = page.url().split("/").pop() ?? "";
  const finished = await waitForJob(page, id);
  expect(finished.status).toBe("COMPLETED");
  const progress = await page.evaluate(async (jobId) => {
    const response = await fetch(`/api/admin/jobs/${jobId}`);
    return (await response.json()) as { total: number; processed: number; percent: number };
  }, id);
  expect(progress.total).toBeGreaterThan(0);
  expect(progress.processed).toBe(progress.total);
  expect(progress.percent).toBe(100);
  await expect(page.getByText("COMPLETED").first()).toBeVisible({ timeout: 30_000 });
});

test("admin actions still work without crypto.randomUUID (plain HTTP)", async ({ page }) => {
  // crypto.randomUUID is undefined outside a secure context. Browser tests run
  // on localhost, so remove it explicitly to reproduce a LAN deployment.
  await page.addInitScript(() => {
    Object.defineProperty(Crypto.prototype, "randomUUID", {
      value: undefined,
      configurable: true,
    });
  });
  await page.goto("/admin/login");
  expect(await page.evaluate(() => typeof crypto.randomUUID)).toBe("undefined");

  await login(page);
  await page.goto("/admin/evals");
  await page.getByRole("button", { name: "Start job" }).click();
  await expect(page).toHaveURL(/\/admin\/jobs\//);
  await expect(page.getByText("EVAL started.")).toBeVisible();
});

test("eval lab groups coverage by product and can select a set", async ({ page }) => {
  await login(page);
  await page.goto("/admin/evals");
  const row = page.getByRole("row", { name: /^spring-boot/ });
  await expect(row).toBeVisible();
  await expect(row.getByText("NO EVAL SET")).toHaveCount(0);
  await row.getByRole("button", { name: "Use in launcher" }).click();
  await expect(page.getByRole("combobox", { name: "Eval set" })).toHaveValue(/questions/);
});

test("source advanced options edit structured fields and keep unknown keys", async ({ page }) => {
  await login(page);
  const name = `advanced-source-${Date.now()}`;
  await page.goto("/admin/sources/new");
  await page.getByLabel("Kind").selectOption("DOC_DIR");
  await page.getByLabel("Name", { exact: true }).fill(name);
  await page.getByLabel("Base URI / path").fill(fixtureDir);
  await page.getByLabel("License tag").fill("TEST");
  await page.getByLabel("Include glob").fill("*.md");
  await page.getByLabel("Exclude glob").fill("draft-*");
  await page.getByRole("button", { name: "Save source" }).click();
  await expect(page.getByRole("heading", { name: `Edit ${name}` })).toBeVisible();
  await expect(page.getByLabel("Include glob")).toHaveValue("*.md");
  await expect(page.getByLabel("Exclude glob")).toHaveValue("draft-*");

  await page.getByText("Raw JSON configuration").click();
  const raw = page.getByLabel("Configuration JSON");
  await raw.fill(
    JSON.stringify(
      { product: "e2e", lang: "en", recursive: true, includeGlob: "*.md", customKey: "keep" },
      null,
      2,
    ),
  );
  await page.getByRole("button", { name: "Save source" }).click();
  await expect(page.getByRole("heading", { name: `Edit ${name}` })).toBeVisible();
  await page.getByText("Raw JSON configuration").click();
  await expect(page.getByLabel("Configuration JSON")).toHaveValue(/customKey/);
});

test("admin edits and resets a per-product ranking profile", async ({ page }) => {
  await login(page);
  await page.goto("/admin/ranking");
  await expect(page.getByRole("heading", { name: "Ranking", level: 1 })).toBeVisible();

  const row = page.getByRole("row", { name: /^maven/ });
  await expect(row).toBeVisible();
  await expect(row.getByText("YAML")).toBeVisible();
  await row.getByRole("button", { name: "Edit" }).click();
  const dialog = page.getByRole("dialog", { name: /Ranking profile: maven/ });
  await expect(dialog).toBeVisible();
  await dialog.getByLabel("BM25 operator").selectOption("OR");
  await dialog.getByRole("button", { name: "Save profile" }).click();
  await expect(page.getByText("Ranking profile saved.")).toBeVisible();
  await expect(row.getByText("DB")).toBeVisible();

  await row.getByRole("button", { name: "Reset" }).click();
  const confirm = page.getByRole("dialog", { name: "Reset ranking profile?" });
  await confirm.getByRole("button", { name: "Reset" }).click();
  await expect(page.getByText("Ranking profile reset.")).toBeVisible();
  await expect(row.getByText("YAML")).toBeVisible();
});

test("optimizer page shows the default policy and requires a product", async ({ page }) => {
  await login(page);
  await page.goto("/admin/optimizer");
  await expect(page.getByRole("heading", { name: "Ranking optimizer", level: 1 })).toBeVisible();
  const row = page.getByRole("row", { name: /default/ });
  await expect(row).toBeVisible();
  await expect(row.getByText("BUILT-IN")).toBeVisible();
  await expect(page.getByRole("button", { name: "Start optimization" })).toBeDisabled();
  await row.getByRole("button", { name: "Edit JSON" }).click();
  await expect(page.getByRole("textbox", { name: "Policy JSON" })).toHaveValue(/maxMrrDrop/);
});

test("optimizer runs on a small product and applies the recommendation", async ({ page }) => {
  test.setTimeout(180_000);
  await login(page);
  const sourceName = `opt-source-${Date.now()}`;
  await mutate(page, "/api/admin/sources", {
    id: null,
    kind: "DOC_DIR",
    name: sourceName,
    baseUri: fixtureDir,
    licenseTag: "TEST",
    product: "e2e-opt",
    version: "1",
    lang: "en",
    recursive: true,
    configJson: "{}",
    enabled: true,
  });
  const source = await page.evaluate(async (name) => {
    const response = await fetch("/api/admin/sources");
    const rows = (await response.json()) as Array<{ id: number; name: string }>;
    return rows.find((row) => row.name === name);
  }, sourceName);
  expect(source?.id).toBeGreaterThan(0);

  const ingest = await mutate<{ id: string }>(page, `/api/admin/sources/${source?.id}/ingest`, {
    fullRescan: false,
  });
  const ingestDone = await waitForJob(page, ingest.id);
  expect(ingestDone.status).toBe("COMPLETED");

  const questions = Array.from({ length: 60 }, (_, index) => {
    const suffix = Math.random().toString(36).slice(2, 10);
    return `  - id: opt-${index + 1}-${suffix}\n    question: "What is orion-vector-42?"\n    category: en-natural\n    source: ${sourceName}\n    product: e2e-opt\n    external_id: guide.md\n`;
  }).join("");
  await mutate(page, "/api/admin/evals/sets", {
    name: "e2e-opt-questions.yaml",
    content: `version: 1\nquestions:\n${questions}`,
  });

  const policy = {
    version: 1,
    quality: {
      maxRecallDrop: 1.0,
      maxMrrDrop: 1.0,
      maxStrictMrrDrop: 1.0,
      minQuestionsPerSplit: 10,
      exploratoryBelow: 20,
      allowSmallSets: true,
      minScoreGain: 0.0,
    },
    answerability: {
      enabled: false,
      maxFpr: 1.0,
      minTpr: 0.0,
      rule: "strict",
      probeFile: "answerability-negatives.yaml",
    },
    performance: {
      maxP95RegressionPct: 1.0,
      p95FloorMs: 100000.0,
      rerankP95FloorMs: 100000.0,
      latencyRepeats: 1,
    },
    objective: { qualityWeight: 0.7, latencyWeight: 0.3, qualityMetric: "mrr" },
    budget: {
      screenCandidates: 2,
      fullCandidates: 1,
      validateCandidates: 1,
      maxRuntimeMinutes: 5,
      splitSeed: 42,
    },
    scope: { allowedKnobs: ["bm25Operator"] },
    safety: { requireManualApply: true, requireCorpusFingerprint: true },
  };
  await mutate(page, "/api/admin/optimizer/policies", {
    name: "e2e-opt-policy",
    policyJson: JSON.stringify(policy),
    expectedRev: 0,
  });

  const run = await mutate<{
    id: string;
    baselineRankingRev: number;
  }>(page, "/api/admin/ranking/optimize", {
    product: "e2e-opt",
    evalFile: "e2e-opt-questions.yaml",
    policy: "e2e-opt-policy",
    mode: "keyword",
    topK: 5,
  });
  await expect
    .poll(
      async () =>
        page.evaluate(async (id) => {
          const response = await fetch(`/api/admin/optimizer/runs/${id}`);
          const body = (await response.json()) as { run: { status: string } };
          return body.run.status;
        }, run.id),
      { timeout: 120_000, intervals: [1_000] },
    )
    .toMatch(/COMPLETED|FAILED/);

  const view = await page.evaluate(async (id) => {
    const response = await fetch(`/api/admin/optimizer/runs/${id}`);
    return (await response.json()) as {
      run: { status: string; recommendationCandidateId: number | null; baselineRankingRev: number };
      candidates: Array<{ id: number; stage: string; feasible: boolean; score: number }>;
    };
  }, run.id);
  expect(view.run.status).toBe("COMPLETED");

  // The 60 identical questions over one document saturate baseline MRR at 1.0,
  // so a recommendation that needs a strict score gain depends on sub-millisecond
  // latency noise (minScoreGain: 0.0). This test covers the apply path; the
  // selector is covered by the real run and RankingOptimizerRunTest. Fall back
  // to the best feasible finalist when no strictly better recommendation exists.
  const applyCandidateId =
    view.run.recommendationCandidateId ??
    [...view.candidates]
      .filter((candidate) => candidate.feasible && candidate.stage === "VALIDATE")
      .sort((left, right) => right.score - left.score)[0]?.id ??
    null;
  expect(applyCandidateId).not.toBeNull();
  if (applyCandidateId == null) {
    throw new Error("optimizer run produced no applicable candidate");
  }

  await page.goto(`/admin/optimizer/runs/${run.id}`);
  const candidateTable = page.getByRole("table", { name: "Optimizer candidates" });
  await expect(candidateTable.getByRole("row", { name: /BASELINE/ })).toBeVisible();

  await mutate(page, `/api/admin/optimizer/runs/${run.id}/apply`, {
    candidateId: applyCandidateId,
    expectedRev: view.run.baselineRankingRev,
  });
  await page.goto("/admin/ranking");
  const row = page.getByRole("row", { name: /^e2e-opt/ });
  await expect(row.getByText("DB")).toBeVisible();

  const failingPolicy = {
    version: 1,
    quality: {
      maxRecallDrop: 1.0,
      maxMrrDrop: 1.0,
      maxStrictMrrDrop: 1.0,
      minQuestionsPerSplit: 10,
      exploratoryBelow: 20,
      allowSmallSets: true,
    },
    answerability: {
      enabled: true,
      maxFpr: 0.1,
      minTpr: 0.9,
      rule: "strict",
      probeFile: "does-not-exist.yaml",
    },
    performance: {
      maxP95RegressionPct: 1.0,
      p95FloorMs: 100000.0,
      rerankP95FloorMs: 100000.0,
      latencyRepeats: 1,
    },
    objective: { qualityWeight: 0.7, latencyWeight: 0.3, qualityMetric: "mrr" },
    budget: {
      screenCandidates: 1,
      fullCandidates: 1,
      validateCandidates: 1,
      maxRuntimeMinutes: 5,
      splitSeed: 42,
    },
    scope: { allowedKnobs: ["bm25Operator"] },
    safety: { requireManualApply: true, requireCorpusFingerprint: true },
  };
  await mutate(page, "/api/admin/optimizer/policies", {
    name: "e2e-opt-answerability-fail",
    policyJson: JSON.stringify(failingPolicy),
    expectedRev: 0,
  });
  const failedRun = await mutate<{ id: string }>(page, "/api/admin/ranking/optimize", {
    product: "e2e-opt",
    evalFile: "e2e-opt-questions.yaml",
    policy: "e2e-opt-answerability-fail",
    mode: "keyword",
    topK: 5,
  });
  await expect
    .poll(
      async () =>
        page.evaluate(async (id) => {
          const response = await fetch(`/api/admin/optimizer/runs/${id}`);
          const body = (await response.json()) as { run: { status: string } };
          return body.run.status;
        }, failedRun.id),
      { timeout: 120_000, intervals: [1_000] },
    )
    .toBe("FAILED");

  await page.goto(`/admin/optimizer/runs/${failedRun.id}`);
  await expect(page.getByRole("heading", { name: "Run failed", level: 2 })).toBeVisible();
  await expect(page.getByText(/Baseline fails the policy gates/)).toBeVisible();
  await expect(page.getByText("No feasible recommendation")).toBeHidden();
});

test("optimizer coverage blocks a product with too few questions", async ({ page }) => {
  await login(page);
  const questions = Array.from({ length: 9 }, (_, index) => {
    const suffix = Math.random().toString(36).slice(2, 10);
    return `  - id: small-${index + 1}-${suffix}\n    question: "What is orion-vector-42?"\n    category: en-natural\n    source: e2e-opt-small\n    product: e2e-opt-small\n    external_id: guide.md\n`;
  }).join("");
  await mutate(page, "/api/admin/evals/sets", {
    name: "e2e-opt-small.yaml",
    content: `version: 1\nquestions:\n${questions}`,
  });

  const coverage = await page.evaluate(async () => {
    const response = await fetch(
      "/api/admin/optimizer/coverage?evalFile=e2e-opt-small.yaml&policy=default",
    );
    return (await response.json()) as Array<{
      product: string;
      tune: number;
      validate: number;
      eligible: boolean;
      reason: string | null;
    }>;
  });
  const small = coverage.find((row) => row.product === "e2e-opt-small");
  expect(small).toBeDefined();
  expect(small?.eligible).toBe(false);
  expect((small?.tune ?? 0) + (small?.validate ?? 0)).toBe(9);
  expect(small?.reason).toContain("requires at least 10");

  await page.goto("/admin/optimizer");
  await page.getByLabel("Eval set").selectOption("e2e-opt-small.yaml");
  const option = page.locator('option[value="e2e-opt-small"]');
  await expect(option).toBeDisabled();
  await expect(page.getByRole("row", { name: /e2e-opt-small/ })).toContainText("BLOCKED");
  await expect(page.getByText(/requires at least 10/)).toBeVisible();
  await expect(page.getByRole("button", { name: "Start optimization" })).toBeDisabled();
});
