#!/bin/bash
# Pushes $OUT to the branch ci-results/$RUN_NAME (one commit, no history), so a run can be followed while it is going on.
C=$(mktemp -d); cp -r "$OUT/." "$C/"; find "$C" -size +8M -delete; cd "$C" || exit 1
git init -q; git checkout -q -b r; git add -A
git -c user.name=ci -c user.email=ci@users.noreply.github.com commit -qm "run ${GITHUB_RUN_ID} ${GITHUB_SHA::7}"
git push -qf "https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}" "r:refs/heads/ci-results/${RUN_NAME}"
rm -rf "$C"
