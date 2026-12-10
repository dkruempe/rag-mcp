import { isMap, isSeq, parseDocument, type Document as YamlDocument } from "yaml";
import { Button } from "../../components/ui";

const FIELDS = [
  ["id", "ID"],
  ["question", "Question"],
  ["category", "Category"],
  ["source", "Source"],
  ["product", "Product"],
  ["external_id", "External ID"],
  ["heading_contains", "Heading contains"],
] as const;

/**
 * Structured editor for the common eval-question fields. Unknown YAML keys and
 * advanced fields stay in the raw YAML editor below, so nothing is dropped by
 * opening this form.
 */
export function EvalSetEditor({
  content,
  onChange,
}: {
  content: string;
  onChange: (content: string) => void;
}) {
  let document: YamlDocument.Parsed;
  try {
    document = parseDocument(content);
  } catch (error) {
    return (
      <p className="field-error" role="alert">
        YAML cannot be parsed: {error instanceof Error ? error.message : "unknown error"}
      </p>
    );
  }
  const questions = document.get("questions");
  if (!isSeq(questions)) {
    return (
      <p className="field-hint">
        The YAML has no <code>questions</code> list. Use the raw editor below.
      </p>
    );
  }

  const questionSeq = questions;

  function update(index: number, key: string, value: string) {
    document.setIn(["questions", index, key], value);
    onChange(document.toString());
  }

  function add() {
    document.addIn(["questions"], {
      id: `q-${questionSeq.items.length + 1}`,
      question: "New test question",
      category: "en-natural",
      source: "source",
      product: "product",
      external_id: "document-id",
    });
    onChange(document.toString());
  }

  function remove(index: number) {
    document.deleteIn(["questions", index]);
    onChange(document.toString());
  }

  return (
    <div className="stack">
      <div className="table-wrap">
        <table className="data-table">
          <caption className="visually-hidden">Evaluation test cases</caption>
          <thead>
            <tr>
              {FIELDS.map(([, label]) => (
                <th key={label} scope="col">
                  {label}
                </th>
              ))}
              <th scope="col">Action</th>
            </tr>
          </thead>
          <tbody>
            {questionSeq.items.map((item, index) => (
              <tr key={index}>
                {FIELDS.map(([key]) => {
                  const value = isMap(item) ? item.get(key) : "";
                  return (
                    <td key={key}>
                      <input
                        className="control"
                        value={
                          typeof value === "string" ||
                          typeof value === "number" ||
                          typeof value === "boolean"
                            ? String(value)
                            : ""
                        }
                        onChange={(event) => update(index, key, event.target.value)}
                        aria-label={`Question ${index + 1} ${key}`}
                      />
                    </td>
                  );
                })}
                <td>
                  <button className="button-link" type="button" onClick={() => remove(index)}>
                    Remove
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <div className="form-actions">
        <Button size="sm" onClick={add}>
          Add question
        </Button>
      </div>
    </div>
  );
}
