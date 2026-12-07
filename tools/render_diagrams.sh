#!/usr/bin/env bash
# Renders docs/diagrams/*.mmd to SVG with the official Mermaid CLI (npm @mermaid-js/mermaid-cli, MIT).
# The CLI downloads a headless Chrome through puppeteer on first install. Run from any directory.
# Usage: tools/render_diagrams.sh [work-dir]   (work-dir holds node_modules, default $TMPDIR/mmd-render)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="${1:-${TMPDIR:-/tmp}/mmd-render}"
mkdir -p "$WORK"; cd "$WORK"
[ -d node_modules/@mermaid-js ] || npm install @mermaid-js/mermaid-cli
echo '{"args":["--no-sandbox"]}' > puppeteer.json   # needed when running as root in a container
for f in "$ROOT"/docs/diagrams/*.mmd; do
  npx mmdc -i "$f" -o "${f%.mmd}.svg" -p puppeteer.json
done
