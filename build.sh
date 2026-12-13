#!/bin/sh
# Build out/Rustler-Android-<version>-lazy.apk (Clean-Room Lazy JIT, no PC files needed at build time)
# or out/Rustler-Android-<version>-aot.apk (Self-Build AOT from your own PC copy of Rustler) in Docker.
#   ./build.sh --lazy
#   ./build.sh "/path/to/Rustler"   (folder containing UnityPlayer.dll + Rustler_Data/)
# Optional env: JOBS=8, FORCE=1, IMAGE=rustler-build,
#               RL_KEYSTORE, RL_KEYSTORE_PASSWORD, RL_KEY_ALIAS, RL_KEY_PASSWORD
set -e
ROOT=$(cd "$(dirname "$0")" && pwd)
ARG=${1:?usage: ./build.sh --lazy | </path/to/Rustler>}
IMAGE=${IMAGE:-rustler-build}

if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
  echo "== building Docker image $IMAGE (first run only)"
  docker build -t "$IMAGE" "$ROOT/docker"
fi

if [ "$ARG" = "--lazy" ]; then
  exec docker run --rm \
    -v "$ROOT":/w \
    -w /w \
    -e JOBS="${JOBS:-$(nproc 2>/dev/null || echo 8)}" \
    -e FORCE="${FORCE:-}" \
    -e RL_KEYSTORE="${RL_KEYSTORE:-}" \
    -e RL_KEYSTORE_PASSWORD="${RL_KEYSTORE_PASSWORD:-}" \
    -e RL_KEY_ALIAS="${RL_KEY_ALIAS:-}" \
    -e RL_KEY_PASSWORD="${RL_KEY_PASSWORD:-}" \
    "$IMAGE" sh tools/build.sh --lazy
fi

MOUNT=$(cd "$ARG" && pwd)
exec docker run --rm \
  -v "$ROOT":/w \
  -v "$MOUNT":/game:ro \
  -w /w \
  -e JOBS="${JOBS:-$(nproc 2>/dev/null || echo 8)}" \
  -e FORCE="${FORCE:-}" \
  -e RL_KEYSTORE="${RL_KEYSTORE:-}" \
  -e RL_KEYSTORE_PASSWORD="${RL_KEYSTORE_PASSWORD:-}" \
  -e RL_KEY_ALIAS="${RL_KEY_ALIAS:-}" \
  -e RL_KEY_PASSWORD="${RL_KEY_PASSWORD:-}" \
  "$IMAGE" sh tools/build.sh /game
