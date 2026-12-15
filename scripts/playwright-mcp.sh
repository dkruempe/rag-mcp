#!/usr/bin/env bash
# Launches the Playwright MCP server with the local browser libraries when the
# distribution does not provide them system-wide. CI and normal desktop
# installations need no extra setup; this wrapper is a no-op there.
set -euo pipefail

extra="${PLAYWRIGHT_EXTRA_LIBS:-$HOME/.local/share/playwright-deps/usr/lib/x86_64-linux-gnu}"
if [[ -d "$extra" ]]; then
  export LD_LIBRARY_PATH="$extra${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
fi

# Playwright MCP defaults to a system Chrome channel. Use the bundled Chromium
# from the Playwright cache unless the caller pinned an executable explicitly.
args=("$@")
if [[ " ${args[*]:-} " != *" --executable-path "* ]]; then
  if [[ -n "${PLAYWRIGHT_EXECUTABLE_PATH:-}" ]]; then
    args+=("--executable-path" "$PLAYWRIGHT_EXECUTABLE_PATH")
  else
    chromium="$(find "$HOME/.cache/ms-playwright" -path '*/chrome-linux64/chrome' -type f 2>/dev/null \
      | sort -V | tail -n 1)"
    if [[ -n "$chromium" ]]; then
      args+=("--executable-path" "$chromium")
    fi
  fi
fi

exec playwright-mcp "${args[@]}"
