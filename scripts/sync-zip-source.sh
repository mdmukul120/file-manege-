#!/usr/bin/env bash
# Sync PHP webroot files from a backup ZIP URL into server/public/.
#
# Usage:
#   scripts/sync-zip-source.sh <direct-zip-url>
#   SOURCE_ZIP_URL=<direct-zip-url> scripts/sync-zip-source.sh
#
# What it does:
#   - downloads the ZIP (a backup you own / are authorised to use)
#   - extracts it safely (no path traversal)
#   - skips log files (error_log can be multiple GB) and dotfiles
#     (.htaccess / .user.ini / php.ini are server config, not app files;
#      they do not apply to a FrankenPHP container)
#   - copies everything else into server/public/ preserving paths
# This script only ADDS/UPDATES files; it never deletes. Review the
# result with `git status` / `git diff` before deploying.
set -euo pipefail

SRC="${1:-${SOURCE_ZIP_URL:-}}"
if [ -z "$SRC" ]; then
  echo "Usage: $0 <direct-zip-url>   (or set SOURCE_ZIP_URL)" >&2
  exit 2
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/server/public"
mkdir -p "$DEST"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

echo "Downloading $SRC"
if [[ "$SRC" == file://* ]]; then
  cp "${SRC#file://}" "$WORK/backup.zip"
elif [[ "$SRC" == /* ]] || [[ "$SRC" == ./* ]]; then
  cp "$SRC" "$WORK/backup.zip"
else
  curl -L --fail --retry 3 -o "$WORK/backup.zip" "$SRC"
fi

python3 - "$WORK/backup.zip" "$DEST" <<'PY'
import posixpath
import sys
import zipfile
from pathlib import Path

zip_path, dest = sys.argv[1], Path(sys.argv[2])
dest.mkdir(parents=True, exist_ok=True)

SKIP_NAMES = {"error_log", ".htaccess", ".htaccesssss", ".user.ini", "php.ini"}

with zipfile.ZipFile(zip_path) as zf:
    names = [n for n in zf.namelist() if n and not n.endswith("/")]
    # If every safe entry lives under one top folder, strip that folder.
    safe = [n for n in names if ".." not in n.split("/") and not n.startswith(".")]
    tops = {n.split("/")[0] for n in safe if "/" in n}
    strip = ""
    if len(tops) == 1:
        top = next(iter(tops))
        if any(n.startswith(top + "/") and n.endswith(".php") for n in names):
            strip = top + "/"

    copied, skipped = [], []
    for name in names:
        rel = name[len(strip):] if strip and name.startswith(strip) else name
        parts = [p for p in rel.split("/") if p not in ("", ".")]
        if not parts or any(p == ".." for p in parts):
            skipped.append(name)
            continue
        base = parts[-1]
        if base in SKIP_NAMES or base.endswith(".log") or base.startswith("."):
            skipped.append(rel)
            continue
        target = dest.joinpath(*parts)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(zf.read(name))
        copied.append(rel)

print(f"Copied {len(copied)} files into {dest}")
php = [c for c in copied if c.endswith(".php")]
print(f"PHP files ({len(php)}):")
for p in php:
    print(f"  {p}")
if skipped:
    print(f"Skipped {len(skipped)} entries (logs/server-config):")
    for s in skipped[:20]:
        print(f"  {s}")
    if len(skipped) > 20:
        print(f"  ... and {len(skipped) - 20} more")
PY

echo "Sync done. Review with: git -C \"$ROOT\" status --short server/public"
