// Reproducible live check for the ten answerability cases in 04_test_report.md.
// Usage: start a serve instance (default http://127.0.0.1:18080) and run
//   node audit/implementation/answerability-check.mjs
// It only reads the API and writes answerability-results.json next to itself.
import { writeFileSync } from "node:fs";

const base = "http://127.0.0.1:18080";
const cases = [
  ["A1", "SQL statement (audit case A)", "SELECT * FROM table", "", "too_general"],
  ["A2", "German DB2 question (audit case B)", "Wie starte ich ein DB2-Subsystem?", "db2-luw", "answerable"],
  ["A3", "Unique command identifier", "db2start", "db2-luw", "answerable"],
  ["A4", "No corpus match", "zqxv plmnb qwrt", "", "no_match_or_unanswerable"],
  ["A5", "Too general noun", "table", "", "too_general"],
  ["A6", "Ambiguous product term", "COMMIT", "", "ambiguous"],
  ["A7", "Several relevant sources", "How do I configure a connection pool?", "", "answerable"],
  ["A8", "Conflicting products in one question", "How do I start a CICS transaction in DB2?", "", "ambiguous"],
  ["A9", "Insufficient evidence", "How do I configure TLS termination for a Kubernetes ingress?", "", "unanswerable"],
  ["A10", "Clearly supported English question", "How do I start a DB2 subsystem?", "db2-luw", "answerable"],
];

const out = [];
for (const [id, label, q, product, expectation] of cases) {
  const url = new URL(base + "/api/search");
  url.searchParams.set("q", q);
  url.searchParams.set("mode", "hybrid");
  url.searchParams.set("top_k", "8");
  if (product) url.searchParams.set("product", product);
  const response = await fetch(url);
  const data = await response.json();
  const r = data.result;
  out.push({
    id,
    label,
    query: q,
    product: product || null,
    httpStatus: response.status,
    expectation,
    hits: r?.hits?.length ?? 0,
    topHit: r?.hits?.[0]
      ? { title: r.hits[0].title, heading: r.hits[0].headingPath, page: r.hits[0].pageFrom }
      : null,
    totalMatches: r?.totalMatches ?? null,
    answerable: r?.answerable ?? null,
    status: r?.answerabilityStatus ?? null,
    reason: r?.answerabilityReason ?? null,
    confidence: r?.confidence ?? null,
    coverageV1: r?.coverageV1 ?? null,
    candidateMatches: r?.candidateMatches ?? null,
    mode: r?.mode ?? null,
    expandedQuery: r?.expandedQuery ?? null,
    displayedMessage: !r
      ? "Search error"
      : r.answerable
        ? "The knowledge base can answer this"
        : r.answerabilityStatus === "query_too_generic"
          ? "The question is too general"
          : r.answerabilityStatus === "no_match"
            ? "No matching evidence found"
            : "Relevant passages found, but no reliable answer",
  });
}
writeFileSync(new URL("./answerability-results.json", import.meta.url), JSON.stringify(out, null, 2));
for (const row of out) {
  console.log(
    `${row.id} ${row.status} answerable=${row.answerable} conf=${row.confidence} hits=${row.hits}/${row.totalMatches} top=${row.topHit?.title ?? "-"}`,
  );
}
