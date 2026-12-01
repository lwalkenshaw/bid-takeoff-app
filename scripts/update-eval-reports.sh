#!/usr/bin/env bash
# Copies the eval reports written by `mvn verify` into evals/, where they are kept in git so a
# reader can see the numbers without running anything. Run it after changing a prompt, a model,
# the chunking, the ranking or the checks, and commit the difference.
set -euo pipefail
cd "$(dirname "$0")/.."
found=0
for report in services/*/target/eval-reports/*.md; do
  [ -f "$report" ] || continue
  cp "$report" evals/
  echo "updated evals/$(basename "$report")"
  found=1
done
[ "$found" = 1 ] || { echo "No reports found. Run: EVAL_REQUIRE_HYBRID=true mvn verify"; exit 1; }
