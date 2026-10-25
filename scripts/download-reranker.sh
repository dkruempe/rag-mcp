#!/usr/bin/env bash
# Downloads the multilingual mMARCO cross-encoder used for the optional
# top-N rerank. Files land in ${KB_HOME:-./data}/models.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
MODEL_DIR="$HOME_DIR/models"
BASE="https://huggingface.co/cross-encoder/mmarco-mMiniLMv2-L12-H384-v1/resolve/main"

mkdir -p "$MODEL_DIR"

download() {
  local url="$1" target="$2"
  if [[ -s "$target" ]]; then
    echo "keep   $target"
    return
  fi
  echo "fetch  $url"
  curl -fL --retry 3 --retry-delay 2 -o "$target.part" "$url"
  mv "$target.part" "$target"
}

download "$BASE/onnx/model_quint8_avx2.onnx" \
  "$MODEL_DIR/mmarco-mMiniLMv2-L12-H384-v1.onnx"
download "$BASE/tokenizer.json" \
  "$MODEL_DIR/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json"

ls -lh "$MODEL_DIR/mmarco-mMiniLMv2-L12-H384-v1.onnx" \
  "$MODEL_DIR/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json"
echo "Rerank model ready. Restart serve; no index rebuild needed."
