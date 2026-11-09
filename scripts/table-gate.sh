#!/usr/bin/env bash
# Table-retrieval acceptance gate. Compares eval-report.json against the
# checked-in pin and the 80 % TableSectionTerm threshold.
#
#   scripts/table-gate.sh --set=blind --accept --report=path/eval-report.json
#   scripts/table-gate.sh --set=natural --record --report=path/eval-report.json
#   scripts/table-gate.sh --set=blind --compare=path/pre-w2/eval-report.json \
#       --report=path/eval-report.json
#
# The release baseline tree ($KB_HOME/eval/baseline) is deliberately not used;
# table baselines live in $KB_HOME/eval/table-baseline.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PIN="${TABLE_TARGET_PIN:-$ROOT/scripts/table-target.json}"
SET=""
REPORT=""
MODE="accept"
COMPARE=""

for arg in "$@"; do
    case "$arg" in
        --set=*) SET="${arg#*=}" ;;
        --report=*) REPORT="${arg#*=}" ;;
        --compare=*) COMPARE="${arg#*=}"; MODE="compare" ;;
        --record) MODE="record" ;;
        --accept) MODE="accept" ;;
        --write-pin) MODE="write-pin" ;;
        -h|--help)
            sed -n '2,14p' "$0" | sed 's/^# \{0,1\}//'
            exit 0
            ;;
        *) echo "table-gate: unknown argument $arg" >&2; exit 2 ;;
    esac
done

if [[ -z "$SET" ]]; then
    echo "table-gate: --set=blind|natural|fresh12 is required" >&2
    exit 2
fi
if [[ -z "$REPORT" ]]; then
    echo "table-gate: --report=<eval-report.json> is required" >&2
    exit 2
fi
if [[ ! -f "$PIN" ]]; then
    echo "table-gate: missing pin $PIN" >&2
    exit 2
fi
if [[ ! -f "$REPORT" ]]; then
    echo "table-gate: missing report $REPORT" >&2
    exit 2
fi

python3 - "$PIN" "$REPORT" "$SET" "$MODE" "$COMPARE" "$ROOT" "${KB_HOME:-}" <<'PY'
import json, math, os, sys
pin_path, report_path, set_name, mode, compare_path, root, kb_home = sys.argv[1:8]

def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)

pin = load(pin_path)
report = load(report_path)

if set_name not in pin:
    sys.exit(f"table-gate: pin has no set '{set_name}'")
expected = pin[set_name]

# 1. Pin and corpus identity. A shrunken denominator must never pass.
if not expected.get("table_target_total") or not expected.get("anchors"):
    sys.exit("table-gate: pin is empty or incomplete")
if report.get("corpus_content_sha256") != expected.get("corpus_content_sha256"):
    sys.exit("table-gate: corpus content sha differs from pin")
if report.get("eval_file_sha256") != expected.get("eval_file_sha256"):
    sys.exit("table-gate: eval file sha differs from pin")
if report.get("table_target_total") != expected.get("table_target_total"):
    sys.exit(f"table-gate: target total {report.get('table_target_total')} != "
             f"pin {expected.get('table_target_total')}")
if report.get("table_target_anchors") != expected.get("anchors"):
    sys.exit("table-gate: target anchor set differs from pin")

if mode == "record":
    if not kb_home:
        sys.exit("table-gate: KB_HOME is required for --record")
    out_dir = os.path.join(kb_home, "eval", "table-baseline")
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, f"{set_name}.json")
    with open(out, "w", encoding="utf-8") as f:
        json.dump(report, f, indent=1)
    print(f"table-gate: recorded {out}")
    sys.exit(0)

if mode == "write-pin":
    pin[set_name] = {
        "corpus_content_sha256": report.get("corpus_content_sha256"),
        "eval_file_sha256": report.get("eval_file_sha256"),
        "table_target_total": report.get("table_target_total"),
        "anchors": report.get("table_target_anchors"),
        "excluded_anchors": report.get("table_excluded_anchors"),
    }
    with open(pin_path, "w", encoding="utf-8") as f:
        json.dump(pin, f, indent=1)
    print(f"table-gate: wrote pin set '{set_name}'")
    sys.exit(0)

if mode == "compare":
    if not compare_path:
        sys.exit("table-gate: --compare requires a pre-W2 report")
    before = load(compare_path)
    for key in ("section_count", "doc_term_count"):
        if report.get(key, 0) < before.get(key, 0):
            sys.exit(f"table-gate: {key} regressed "
                     f"{before.get(key, 0)} -> {report.get(key, 0)}")
    print("table-gate: Section@10 and DocTerm@10 did not regress")
    sys.exit(0)

# 2. Acceptance run must actually run the branch and must not stack the boost.
if not report.get("table_branch_enabled"):
    sys.exit("table-gate: table_branch_enabled=false; acceptance needs the branch")
if report.get("table_boost", 0) > 0:
    sys.exit("table-gate: table_boost>0; acceptance needs the structural branch only")
if report.get("table_branch_active_questions", 0) <= 0:
    sys.exit("table-gate: table_branch_active_questions=0")
effective = report.get("table_branch_weight")
if effective is None:
    sys.exit("table-gate: missing table_branch_weight")
if effective == 0:
    sys.exit("table-gate: effective table branch weight is 0")

total = report["table_target_total"]
threshold = math.ceil(0.80 * total)
count = report.get("table_section_term_count", 0)
print(f"table-gate: {set_name} TableSectionTerm@10 {count}/{total} "
      f"(threshold {threshold}, {count / total:.1%})")
if count < threshold:
    sys.exit(f"table-gate: {count} < {threshold}")
print("table-gate: PASS")
PY
