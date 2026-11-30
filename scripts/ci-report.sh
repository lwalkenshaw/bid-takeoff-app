#!/usr/bin/env bash
# Posts the useful part of a failed CI log as a comment on the commit, so a failure can be read
# without opening the Actions UI. Usage: ci-report.sh "<job name>" <log file>
set -uo pipefail
title="$1"; log="$2"
[ -f "$log" ] || { echo "no log at $log"; exit 0; }
{
  echo "### CI failed: $title"
  echo
  echo '```'
  # Lines that usually name the problem, then the end of the log for context.
  grep -n -E 'ERROR|FAIL|Caused by|BUILD|error TS|✘|Tests run:.*(Failures: [1-9]|Errors: [1-9])' "$log" | cut -c1-400 | head -120
  echo '--- last lines ---'
  tail -n 120 "$log" | cut -c1-400
  echo '```'
} | head -c 60000 > /tmp/ci-report.md
gh api "repos/$GITHUB_REPOSITORY/commits/$GITHUB_SHA/comments" -F body=@/tmp/ci-report.md --silent || echo "could not post the report"
