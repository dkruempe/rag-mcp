#!/usr/bin/env bash
# Downloads the multilingual-e5-small ONNX model and tokenizer used by the
# optional vector branch. Files land in ${KB_HOME:-./data}/models.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HOME_DIR="${KB_HOME:-$ROOT/data}"
MODEL_DIR="$HOME_DIR/models"
BASE="https://huggingface.co/Xenova/multilingual-e5-small/resolve/main"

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

download "$BASE/onnx/model_int8.onnx" "$MODEL_DIR/multilingual-e5-small.onnx"
download "$BASE/tokenizer.json" "$MODEL_DIR/tokenizer.json"

ls -lh "$MODEL_DIR/multilingual-e5-small.onnx" "$MODEL_DIR/tokenizer.json"
echo "Model ready. Run: java -jar target/kb.jar --kb.mode=rebuild-index"
