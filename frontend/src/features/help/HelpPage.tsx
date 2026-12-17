import { Link } from "react-router-dom";
import { Card } from "../../components/ui";
import { PageHeader } from "../../components/layout/PageHeader";

const TERMS: Array<[string, string]> = [
  [
    "Answerability",
    "A verdict on whether the retrieved evidence supports answering the question. It is independent of retrieval scores; a passage can rank first and still be weak evidence.",
  ],
  [
    "Confidence / evidence coverage",
    "The confidence scalar describes evidence support, not the probability that a generated answer would be correct. Its basis is shown with it: question-term coverage, IDF-weighted evidence coverage, an exact identifier anchor, or a calibrated answerability probability.",
  ],
  [
    "Answerability statuses",
    "The banner reports a stable status with the same reason. insufficient_evidence means passages were found but do not support a reliable answer; partial_evidence means some evidence is available but part of the question is missing; no_match means no passage matched; query_too_generic means the question has only generic syntax words; offset_exhausted means the page is past the last match; conflicting_evidence means passages disagree within the same scope.",
  ],
  [
    "Chunk",
    "A passage-sized unit of a document. Citations use the chunk's document and line range, for example [102:L50748-L50758].",
  ],
  [
    "BM25",
    "The lexical ranking function. It rewards exact words and rare terms, so identifiers and command names rank well.",
  ],
  [
    "Vector search",
    "Embedding-based similarity. It finds paraphrases and translations, but can also match loosely related prose.",
  ],
  [
    "Hybrid / RRF",
    "Hybrid retrieval merges BM25 and vector ranks with Reciprocal Rank Fusion (RRF), then applies heading and document reranks.",
  ],
  [
    "Deep mode",
    "Hybrid retrieval plus a passage rerank cascade for one request. It trades latency for precision; when passage rerank is unavailable the response falls back to hybrid and says so.",
  ],
  [
    "Automatic product scope",
    "Without an explicit product filter, search may scope to a single product named in the question or clearly supported by corpus term evidence. The answerability panel and Query transparency show the effective product and version plus the technical scope reason; an explicit product filter always wins. If the automatically selected product has no hits, retrieval falls back to all products.",
  ],
  [
    "Partial evidence (multi-product)",
    "A question that names several products is split into product-scoped sub-questions in MCP search. Partial evidence means at least one part has answerable evidence while another product or sub-question is missing; it is never presented as a complete answer. The web search page shows one scoped result; multi-product aggregation detail is available through MCP.",
  ],
  [
    "Truncated",
    "The query, the candidate window or the returned page was cut at a configured limit. Paging or a narrower question reaches the rest.",
  ],
];

export function HelpPage() {
  return (
    <div className="stack">
      <PageHeader
        eyebrow="Help"
        title="How this knowledge base works"
        lead="A short guide to search modes, evidence, citations and the vocabulary used in the interface."
        actions={
          <>
            <Link className="button primary" to="/search">
              Search
            </Link>
            <Link className="button secondary" to="/documents">
              Browse documents
            </Link>
          </>
        }
      />

      <Card
        title="The core workflow"
        description="Question → evidence → citation → original source."
      >
        <ol className="link-list">
          <li>
            Ask a normal question in English when possible; English ranks best in this corpus.
          </li>
          <li>
            Read the answerability banner and its status. Only <code>insufficient_evidence</code>{" "}
            and <code>partial_evidence</code> mean weak or incomplete evidence; other negative
            verdicts say something specific: <code>no_match</code> (no passage matched),{" "}
            <code>query_too_generic</code> (add a product, command or code),{" "}
            <code>offset_exhausted</code> (this page is past the last match) or{" "}
            <code>conflicting_evidence</code> (sources disagree within the same scope).
          </li>
          <li>
            Open a cited passage to see the highlighted chunk with its section and line range.
          </li>
          <li>
            Use <strong>Copy citation</strong> or the <code>[doc:lines]</code> link to refer to the
            exact location. PDF sources also offer the page-wise original.
          </li>
        </ol>
      </Card>

      <Card title="Search tips">
        <ul className="link-list">
          <li>
            Product filters are optional. Without one, search automatically scopes to a product
            named in the question or strongly supported by corpus term evidence; the effective scope
            and scope reason are shown after the search, and an explicit product filter wins.
          </li>
          <li>Use product filters when a term exists in several manuals.</li>
          <li>Use keyword mode for exact commands, error codes and identifiers.</li>
          <li>
            Use deep mode when precision matters more than response time; if passage rerank is
            unavailable, the result says that it fell back to hybrid.
          </li>
          <li>
            German questions are expanded with a technical glossary; the expansion is shown under
            Query transparency as Expanded query.
          </li>
          <li>
            Very general statements such as “SELECT * FROM table” are reported as too general
            instead of being answered from common words.
          </li>
          <li>
            Questions that name several products can return partial evidence: one product or
            sub-question is covered while another is missing. Partial evidence is never labelled as
            a complete answer.
          </li>
        </ul>
      </Card>

      <Card title="Glossary">
        <dl className="key-value-list">
          {TERMS.map(([term, text]) => (
            <div className="key-value-row" key={term}>
              <dt>{term}</dt>
              <dd>{text}</dd>
            </div>
          ))}
        </dl>
      </Card>

      <Card title="Keyboard and accessibility">
        <ul className="link-list">
          <li>Tab starts with Skip to content.</li>
          <li>Escape closes the mobile navigation and returns focus to its button.</li>
          <li>Status changes and copy confirmations are announced in a polite live region.</li>
          <li>The theme control cycles System → Dark → Light → System.</li>
        </ul>
      </Card>

      <Card title="What is in the corpus?">
        <p>
          The <Link to="/">dashboard</Link> lists configured sources and document counts; the{" "}
          <Link to="/documents">document list</Link> can be searched by title and filtered by
          product, language and source. Operators can inspect ingestion and quality data in the
          admin console when it is enabled.
        </p>
      </Card>
    </div>
  );
}
