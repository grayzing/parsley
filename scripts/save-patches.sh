#!/usr/bin/env bash
# Saves every change made to Molly's own files in upstream/ as one patch.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
mkdir -p "$ROOT/patches"
git -C "$ROOT/upstream" diff --binary > "$ROOT/patches/0001-sidephone.patch"
