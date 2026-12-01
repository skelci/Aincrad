#!/usr/bin/env bash
# Aincrad Build and Deploy Script
# Builds the single Gradle artifact (client mod + Paper plugin come out of one build),
# then copies both jars into the Docker server directory.
#
#   aincrad-0.1.0.jar                 -> client mod   (players install this)
#   aincrad-0.1.0-paper-plugin.jar    -> server plugin (renamed Aincrad-paper-plugin.jar)
#
# The server is NOT restarted here; do it explicitly:
#   docker compose -f server/docker-compose.yml restart
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SERVER_DIR="${SCRIPT_DIR}/server"
LIBS_DIR="${REPO_ROOT}/build/libs"
MODS_DIR="${SERVER_DIR}/mods"
PLUGINS_DIR="${SERVER_DIR}/plugins"

log() { echo "[BUILD-DEPLOY] $*"; }
die() { echo "[BUILD-DEPLOY] ERROR: $*" >&2; exit 1; }

copy_verified() {
    local src="$1" dst="$2"
    [[ -f "${src}" ]] || die "missing artifact ${src}"
    mkdir -p "$(dirname "${dst}")"
    cp "${src}" "${dst}"
    local a b
    a="$(md5sum "${src}" | cut -d' ' -f1)"
    b="$(md5sum "${dst}" | cut -d' ' -f1)"
    [[ "${a}" == "${b}" ]] || die "checksum mismatch after copying ${src} -> ${dst}"
    log "installed ${dst} (md5 ${b})"
}

main() {
    log "Building (client mod + Paper plugin)..."
    cd "${REPO_ROOT}"
    if [[ "${1:-}" == "--offline" ]]; then
        ./gradlew build --offline --console=plain
    else
        ./gradlew build --console=plain
    fi

    copy_verified "${LIBS_DIR}/aincrad-0.1.0-paper-plugin.jar" \
                  "${PLUGINS_DIR}/Aincrad-paper-plugin.jar"

    # The client mod is not installed by the server (this is a Paper server).
    # Players need build/libs/aincrad-0.1.0.jar in their own instance mods folder.
    log "client mod ready at ${LIBS_DIR}/aincrad-0.1.0.jar"

    log "Build and deploy complete. Restart the container to load the new plugin."
}

main "$@"
