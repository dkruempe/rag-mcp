#!/usr/bin/env bash
# Reproducible footer/table audit over the local IBM PDF corpus.
#
# Usage:
#   scripts/pdf-footer-audit.sh
#
# Requires the IBM PDFs under data/ibm. The opt-in JUnit test parses every PDF,
# compares bottom-zone table rows before/after footer removal, and writes
# target/pdf-footer-audit.txt. Normal test runs skip this test.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [[ ! -d data/ibm ]]; then
  echo "pdf-footer-audit: data/ibm not found" >&2
  exit 2
fi

mvn -q -Dtest=PdfFooterAuditTest -Dkb.audit.pdf=true test
echo
cat target/pdf-footer-audit.txt
