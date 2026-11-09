#!/usr/bin/env bash
# Self-test for table-gate.sh. Every rejection case must exit non-zero; the
# matching case and the --compare/--record paths must exit 0.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
export TABLE_TARGET_PIN="$TMP/table-target.json"
export KB_HOME="$TMP/kbhome"
cp "$ROOT/scripts/table-target.json" "$TABLE_TARGET_PIN"

python3 - "$TABLE_TARGET_PIN" "$TMP" <<'PY'
import json, math, sys
pin_path, out = sys.argv[1:3]
pin = json.load(open(pin_path))
expected = pin["blind"]
total = expected["table_target_total"]
threshold = math.ceil(0.80 * total)
base = {
    "corpus_content_sha256": expected["corpus_content_sha256"],
    "eval_file_sha256": expected["eval_file_sha256"],
    "table_target_total": total,
    "table_target_anchors": expected["anchors"],
    "table_section_term_count": threshold,
    "table_branch_enabled": True,
    "table_boost": 0.0,
    "table_branch_weight": 5.0,
    "table_branch_active_questions": 1,
    "section_count": 1,
    "doc_term_count": 1,
}
def write(name, **changes):
    value = dict(base)
    value.update(changes)
    with open(f"{out}/{name}.json", "w", encoding="utf-8") as f:
        json.dump(value, f)
write("pass")
write("below", table_section_term_count=threshold - 1)
write("total", table_target_total=total - 1)
write("anchors", table_target_anchors=expected["anchors"][:-1])
write("fingerprint", corpus_content_sha256="0" * 64)
write("disabled", table_branch_enabled=False)
write("boost", table_boost=8.0)
write("weight", table_branch_weight=0.0)
write("active", table_branch_active_questions=0)
with open(f"{out}/empty.json", "w", encoding="utf-8") as f:
    json.dump({}, f)
PY

fail=0
check_reject() {
    local name="$1"
    if "$ROOT/scripts/table-gate.sh" --set=blind --accept --report="$TMP/$name.json" \
            >/dev/null 2>&1; then
        echo "table-gate-selftest: FAIL: $name was accepted" >&2
        fail=1
    fi
}
check_accept() {
    local name="$1"
    if ! "$ROOT/scripts/table-gate.sh" --set=blind --accept --report="$TMP/$name.json" \
            >/dev/null 2>&1; then
        echo "table-gate-selftest: FAIL: $name was rejected" >&2
        fail=1
    fi
}

check_accept pass
check_reject below
check_reject total
check_reject anchors
check_reject fingerprint
check_reject disabled
check_reject boost
check_reject weight
check_reject active
check_reject empty

if ! "$ROOT/scripts/table-gate.sh" --set=blind --record --report="$TMP/pass.json" \
        >/dev/null 2>&1; then
    echo "table-gate-selftest: FAIL: --record" >&2
    fail=1
fi
if ! "$ROOT/scripts/table-gate.sh" --set=blind --compare="$TMP/pass.json" \
        --report="$TMP/pass.json" >/dev/null 2>&1; then
    echo "table-gate-selftest: FAIL: --compare equal" >&2
    fail=1
fi
python3 - "$TMP" <<'PY'
import json, sys
out = sys.argv[1]
value = json.load(open(f"{out}/pass.json"))
value["section_count"] = 0
json.dump(value, open(f"{out}/regressed.json", "w"))
PY
if "$ROOT/scripts/table-gate.sh" --set=blind --compare="$TMP/pass.json" \
        --report="$TMP/regressed.json" >/dev/null 2>&1; then
    echo "table-gate-selftest: FAIL: --compare accepted a regression" >&2
    fail=1
fi

if [[ "$fail" -ne 0 ]]; then
    exit 1
fi
echo "table-gate-selftest: OK"
