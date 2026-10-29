#!/usr/bin/env bash
# Downloads public IBM manuals (PDF) into ${KB_HOME:-./data}/ibm/<set>/.
# Usage: scripts/download-ibm-manuals.sh [all|db2|cobol|cics|zos]
# Docker/host documents: KB_HOME=./documents scripts/download-ibm-manuals.sh all
# These files are IBM copyrighted; keep them internal and respect the license.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
BASE="$HOME_DIR/ibm"
SET="${1:-all}"

case "$SET" in
  all|db2|cobol|cics|zos) ;;
  *)
    echo "unknown set '$SET' (use all|db2|cobol|cics|zos)" >&2
    exit 2
    ;;
esac

fetch() {
  local set="$1" name="$2" url="$3"
  local dir="$BASE/$set"
  local target="$dir/$name"
  if [[ -s "$target" ]]; then
    echo "keep   $set/$name"
    return
  fi
  mkdir -p "$dir"
  echo "fetch  $set/$name"
  curl -fL --retry 3 --retry-delay 3 -o "$target.part" "$url"
  mv "$target.part" "$target"
}

meta() {
  local set="$1" name="$2" json="$3"
  local dir="$BASE/$set"
  mkdir -p "$dir"
  printf '%s\n' "$json" > "$dir/$name.meta.json"
}

case "$SET" in
  all|db2)
    # Db2 11.5 for Linux, UNIX and Windows (public IBM PDF library)
    for f in \
      db2_sql_reference_115.pdf \
      db2_commands_115.pdf \
      db2_config_param_115.pdf \
      db2_perf_tune_115.pdf \
      db2_sec_guide_115.pdf \
      db2_sql_procedural_lang_115.pdf \
      db2_built-in_routines_and_views_115.pdf \
      db2_data_recov_ha_115.pdf \
      db2_api_guide_115.pdf
    do
      fetch db2 "$f" "https://public.dhe.ibm.com/ps/products/db2/info/vr115/pdf/en_US/$f"
      # Db2 LUW and Db2 for z/OS are separate products; db2 stays a search
      # alias only. The sidecar is authoritative over configJson.
      meta db2 "$f" \
        '{"product":"db2-luw","version":"11.5","lang":"en"}'
    done
    ;;&
  all|cobol)
    fetch cobol cobol_programming_guide.pdf \
      "https://www.ibm.com/docs/en/SS6SG3_6.4.0/pdf/pgmvs.pdf"
    fetch cobol cobol_language_reference.pdf \
      "https://publibfp.dhe.ibm.com/epubs/pdf/igy6lr40.pdf"
    ;;&
  all|cics)
    # CICS TS 5.6 official PDFs (complete set is linked from the 6.x PDF page)
    for f in \
      application-programming_pdf.pdf \
      resource-reference_pdf.pdf \
      configuring_pdf.pdf \
      intercommunication_pdf.pdf \
      security-guide_pdf.pdf \
      performance_pdf.pdf
    do
      fetch cics "$f" "https://www.ibm.com/docs/en/SSGMCP_5.6.0/pdf/$f"
    done
    fetch cics cics_start_to_finish.pdf \
      "https://www.redbooks.ibm.com/redbooks/pdfs/sg247952.pdf"
    fetch cics cics_architecture.pdf \
      "https://www.redbooks.ibm.com/redbooks/pdfs/sg248067.pdf"
    ;;&
  all|zos)
    # SQLCODE/SQLSTATE catalog: contains the -904, -911, -913, ... descriptions.
    fetch zos db2z_12_codesbook.pdf \
      "https://www.ibm.com/docs/en/SSEPEK_12.0.0/pdf/db2z_12_codesbook.pdf"
    meta zos db2z_12_codesbook.pdf \
      '{"title":"Db2 12 for z/OS Codes","product":"db2-zos","version":"12","lang":"en"}'
    fetch zos zos_program_management_advanced.pdf \
      "https://www.ibm.com/docs/en/SSLTBW_3.1.0/pdf/ieab200_v3r1.pdf"
    fetch zos zos_basics.pdf \
      "https://www.redbooks.ibm.com/redbooks/pdfs/sg246366.pdf"
    fetch zos zos_abcs_vol1.pdf \
      "https://www.redbooks.ibm.com/redbooks/pdfs/sg246981.pdf"
    fetch zos zos_abcs_vol9.pdf \
      "https://www.redbooks.ibm.com/redbooks/pdfs/sg246989.pdf"
    ;;&
esac

echo
du -sh "$BASE"/* 2>/dev/null || true
