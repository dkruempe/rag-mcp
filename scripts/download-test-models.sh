#!/usr/bin/env bash
# Downloads the small ONNX models the embedding tests use but the product does
# not ship: the e5-small embedding model (384 dim) and its tokenizer. The
# production e5-base model comes from scripts/download-model.sh instead.
#
# Used by the nightly workflow. Files land in ${KB_HOME:-./data}/models, the
# same layout the tests read (data/models/multilingual-e5-small.onnx).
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

# model_quantized.onnx is ~118 MB and matches the dim/quality the tests assert.
download "$BASE/onnx/model_quantized.onnx" "$MODEL_DIR/multilingual-e5-small.onnx"
download "$BASE/tokenizer.json" "$MODEL_DIR/tokenizer.json"

ls -lh "$MODEL_DIR/multilingual-e5-small.onnx" "$MODEL_DIR/tokenizer.json"
echo "Test embedding model ready. Run: mvn -Dtest=OnnxEmbeddingModelTest test"
