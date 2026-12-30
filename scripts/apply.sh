#!/usr/bin/env bash
# Puts our code (overlay/) and our changes (patches/) into the Molly source in upstream/.
# Safe to run again: links are refreshed and patches already in place are skipped.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
UP="$ROOT/upstream"
MOLLY_TAG="v8.37.3-2"
if [ ! -d "$UP/.git" ]; then
  git clone --depth 1 --branch "$MOLLY_TAG" https://github.com/mollyim/mollyim-android.git "$UP"
fi
link() {
  mkdir -p "$(dirname "$UP/$1")"
  ln -sfn "$ROOT/overlay/$1" "$UP/$1"
  grep -qxF "/$1" "$UP/.git/info/exclude" 2>/dev/null || echo "/$1" >> "$UP/.git/info/exclude"
}
link feature/sidephone
link feature/registration/src/main/java/org/signal/registration/sidephone
link feature/registration/src/test/java/org/signal/registration/sidephone
link app/src/main/java/org/thoughtcrime/securesms/sidephone
for p in "$ROOT"/patches/*.patch; do
  if git -C "$UP" apply --reverse --check "$p" 2>/dev/null; then
    echo "already applied: $(basename "$p")"
  else
    git -C "$UP" apply "$p"
    echo "applied: $(basename "$p")"
  fi
done
