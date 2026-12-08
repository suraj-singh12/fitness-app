#!/usr/bin/env bash
# Downloads a pinned PostgreSQL 16.2 distribution (server plus client tools: initdb, pg_ctl, postgres,
# pg_dump, pg_restore, psql, createdb) for local backend testing on Linux x86_64, without Docker or root.
# Source: the pgserver 0.1.4 wheel on PyPI, which bundles an unmodified PostgreSQL build (PostgreSQL licence).
# The archive is verified against a pinned SHA-256 before anything is extracted.
# Usage: scripts/fetch-postgres-tools.sh            prints the bin directory on stdout
#        PG_TOOLS_DIR=/some/dir scripts/fetch-postgres-tools.sh
set -euo pipefail
url="https://files.pythonhosted.org/packages/91/3f/3d628b09d379c368a589ca2f417e318bed7615e5df175c17d570e623b2f3/pgserver-0.1.4-cp311-cp311-manylinux_2_17_x86_64.manylinux2014_x86_64.whl"
sha256="d595789b47624a3d963aa9aa6359da9be31beb7e61f1a45541953242068b8813"
dir="${PG_TOOLS_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/fitness-backend/postgresql-16.2}"
bin="$dir/pgserver/pginstall/bin"

if [ "$(uname -s)-$(uname -m)" != "Linux-x86_64" ]; then
  echo "pinned PostgreSQL bundle is Linux x86_64 only; install PostgreSQL 14+ client and server tools and set PG_BIN instead" >&2
  exit 2
fi
if [ -x "$bin/pg_dump" ] && [ -x "$bin/pg_restore" ] && [ -x "$bin/psql" ] && [ -x "$bin/initdb" ]; then
  echo "$bin"; exit 0
fi
mkdir -p "$dir"
whl="$dir/pgserver.whl"
curl -fsSL --retry 3 -o "$whl.partial" "$url"
actual="$(sha256sum "$whl.partial" | cut -d' ' -f1)"
if [ "$actual" != "$sha256" ]; then
  rm -f "$whl.partial"
  echo "checksum mismatch for $url: expected $sha256, got $actual" >&2; exit 3
fi
mv "$whl.partial" "$whl"
python3 -c 'import sys, zipfile; zipfile.ZipFile(sys.argv[1]).extractall(sys.argv[2])' "$whl" "$dir"
chmod -R u+rwX,go+rX "$dir"
chmod +x "$bin"/*
"$bin/pg_dump" --version >&2
echo "$bin"
