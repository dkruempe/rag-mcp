#!/usr/bin/env bash
# Downloads public IBM manuals (PDF) into ${KB_HOME:-./data}/ibm/<set>/.
# Usage: scripts/download-ibm-manuals.sh [all|hlasm|db2|cobol|cics|zos]
# Docker/host documents: KB_HOME=./documents scripts/download-ibm-manuals.sh all
# These files are IBM copyrighted; keep them internal and respect the license.
#
# IBM publishes no SHA-256 for these PDFs. scripts/ibm-pdf-sha256.txt pins the
# hash of every file this script manages (TOFU: title and page count checked,
# then the hash recorded). Existing files are verified against the pin; a
# mismatch aborts. A downloaded file without a pin is reported as "unpinned"
# and must be recorded (see the file header).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
BASE="$HOME_DIR/ibm"
HASH_FILE="$ROOT/scripts/ibm-pdf-sha256.txt"
SET="${1:-all}"

case "$SET" in
  all|hlasm|db2|cobol|cics|zos) ;;
  *)
    echo "unknown set '$SET' (use all|hlasm|db2|cobol|cics|zos)" >&2
    exit 2
    ;;
esac

pinned_hash() {
  local key="$1"
  [[ -f "$HASH_FILE" ]] || return 0
  awk -v key="$key" '$2 == key { print $1; exit }' "$HASH_FILE"
}

sha256_of() {
  sha256sum "$1" | awk '{print $1}'
}

verify_hash() {
  local set="$1" name="$2" file="$3"
  local key="$set/$name" expected actual
  expected="$(pinned_hash "$key")"
  actual="$(sha256_of "$file")"
  if [[ -z "$expected" ]]; then
    echo "unpinned $key sha256=$actual" >&2
    echo "         record it in scripts/ibm-pdf-sha256.txt" >&2
    return 0
  fi
  if [[ "$expected" != "$actual" ]]; then
    echo "ERROR  SHA-256 mismatch for $key" >&2
    echo "       pinned=$expected" >&2
    echo "       actual=$actual" >&2
    echo "       remove the file deliberately and download it again" >&2
    return 1
  fi
  echo "verify $key sha256=$actual"
}

fetch() {
  local set="$1" name="$2" url="$3"
  local dir="$BASE/$set"
  local target="$dir/$name"
  if [[ -s "$target" ]]; then
    echo "keep   $set/$name"
    verify_hash "$set" "$name" "$target"
    return
  fi
  mkdir -p "$dir"
  echo "fetch  $set/$name"
  curl -fL --retry 3 --retry-delay 3 -o "$target.part" "$url"
  mv "$target.part" "$target"
  verify_hash "$set" "$name" "$target"
}

meta() {
  local set="$1" name="$2" json="$3"
  local dir="$BASE/$set"
  mkdir -p "$dir"
  printf '%s\n' "$json" > "$dir/$name.meta.json"
}

case "$SET" in
  all|hlasm)
    # High Level Assembler for z/OS & z/VM & z/VSE 1.6 (SC26-4940/4941/4943,
    # GC26-8710). Sidecars pin product hlasm/1.6 for the ibm-hlasm source.
    fetch hlasm asmr1024_pdf.pdf \
      "https://www.ibm.com/docs/en/SSENW6_1.6.0/pdf/asmr1024_pdf.pdf"
    meta hlasm asmr1024_pdf.pdf \
      '{"title":"High Level Assembler for z/OS & z/VM & z/VSE: Language Reference","product":"hlasm","version":"1.6","lang":"en"}'
    fetch hlasm asmp1024_pdf.pdf \
      "https://www.ibm.com/docs/en/SSENW6_1.6.0/pdf/asmp1024_pdf.pdf"
    meta hlasm asmp1024_pdf.pdf \
      '{"title":"High Level Assembler for z/OS & z/VM & z/VSE: Programmer'"'"'s Guide","product":"hlasm","version":"1.6","lang":"en"}'
    fetch hlasm asmg1025_pdf.pdf \
      "https://www.ibm.com/docs/en/SSENW6_1.6.0/pdf/asmg1025_pdf.pdf"
    meta hlasm asmg1025_pdf.pdf \
      '{"title":"High Level Assembler for z/OS & z/VM & z/VSE: General Information","product":"hlasm","version":"1.6","lang":"en"}'
    fetch hlasm asmtug25_pdf.pdf \
      "https://www.ibm.com/docs/en/SSENW6_1.6.0/pdf/asmtug25_pdf.pdf"
    meta hlasm asmtug25_pdf.pdf \
      '{"title":"High Level Assembler for z/OS & z/VM & z/VSE: Toolkit Feature User'"'"'s Guide","product":"hlasm","version":"1.6","lang":"en"}'
    ;;&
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
    # z/OS 3.2 MVS Assembler Services Guide (SA23-1368). The sidecar keeps the
    # document at product zos/3.2 although the source configJson says 3.1.
    fetch zos ieaa600_v3r2.pdf \
      "https://www.ibm.com/docs/en/SSLTBW_3.2.0/pdf/ieaa600_v3r2.pdf"
    meta zos ieaa600_v3r2.pdf \
      '{"title":"z/OS MVS Assembler Services Guide","product":"zos","version":"3.2","lang":"en"}'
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
