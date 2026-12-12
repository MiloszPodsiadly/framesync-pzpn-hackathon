#!/usr/bin/env bash
set -euo pipefail

FRAMESYNC_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
FRAMESYNC_RUNNER="${FRAMESYNC_ROOT}/backend/offline-runner/build/install/framesync-offline/bin/framesync-offline"
if [[ ! -x "${FRAMESYNC_RUNNER}" ]]; then
  printf '%s\n' 'FrameSync runtime is missing. Build it once with :backend:offline-runner:installDist.' >&2
  exit 127
fi
exec "${FRAMESYNC_RUNNER}" "$@"
