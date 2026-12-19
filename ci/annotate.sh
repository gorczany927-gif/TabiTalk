#!/usr/bin/env bash
# Run a command; if it fails, show its last output lines as a GitHub error annotation.
# (Actions logs of this repo are hard to read from a phone and from Claude's tools,
# so failures must be readable from the annotations alone.)
# Usage: ci/annotate.sh "<what this does>" cmd args...
what="$1"; shift
log=$(mktemp)
"$@" > "$log" 2>&1
code=$?
cat "$log"
if [ $code -ne 0 ]; then
  msg=$(grep -v '^\s*$' "$log" | tail -n 25 | cut -c1-200 | sed -e 's/%/%25/g' | awk '{printf "%s%%0A", $0}')
  echo "::error title=${what} failed (exit ${code})::${msg}"
fi
rm -f "$log"
exit $code
