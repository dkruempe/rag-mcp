#!/usr/bin/env python3
"""Cohen's kappa for two answerability label files.

Usage:
    scripts/pi-kappa.py LABELS_A.csv LABELS_B.csv [--list]

Both files need the columns `id` and `supported` (1/0; empty rows are skipped).
Prints per-annotator pi, observed agreement, expected agreement and kappa, plus
the disagreement ids. Exit code 1 when kappa < 0.7, the threshold from
docs/PLAN-ANSWERABILITY-2026-10-30.md.
"""
import csv
import sys


def load(path):
    labels = {}
    with open(path, newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            value = (row.get("supported") or "").strip()
            if value in ("0", "1"):
                labels[row["id"].strip()] = int(value)
    return labels


def main(argv):
    if len(argv) < 3:
        print(__doc__)
        return 2
    a, b = load(argv[1]), load(argv[2])
    ids = sorted(set(a) & set(b))
    if not ids:
        print("no overlapping labelled ids")
        return 2
    pairs = [(a[i], b[i]) for i in ids]
    n = len(pairs)
    agree = sum(1 for x, y in pairs if x == y)
    po = agree / n
    pa = sum(x for x, _ in pairs) / n
    pb = sum(y for _, y in pairs) / n
    pe = pa * pb + (1 - pa) * (1 - pb)
    kappa = 1.0 if pe == 1.0 else (po - pe) / (1 - pe)
    print(f"annotator A pi = {pa:.4f} (n={n})")
    print(f"annotator B pi = {pb:.4f} (n={n})")
    print(f"observed agreement = {po:.4f}")
    print(f"expected agreement = {pe:.4f}")
    print(f"Cohen's kappa      = {kappa:.4f}")
    if "--list" in argv or kappa < 0.7:
        print("\ndisagreements:")
        for i in ids:
            if a[i] != b[i]:
                print(f"  {i}: A={a[i]} B={b[i]}")
    if kappa < 0.7:
        print("\nkappa below 0.7: tighten the definition before training anything.")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
