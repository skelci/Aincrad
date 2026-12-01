#!/bin/sh
# World-only wipe. Player data lives in data/players (bukkit.yml
# player-data-folder) and plugin state in data/Aincrad - both survive.
#
# The floor dimensions (world_aincrad_floor_N) are NOT touched here; if you
# want those gone too, stop the server and remove them by hand - this script
# deliberately keeps its blast radius small and always backs up first.
set -e
cd "$(dirname "$0")"

if [ "$1" != "--yes" ]; then
    echo "Refusing to wipe worlds without confirmation."
    echo "Usage: sh wipe-world.sh --yes    (takes a data backup into data_backups/ first)"
    exit 1
fi

echo "Backing up data/ before the wipe..."
sh backup-data.sh
ls -1t data_backups 2>/dev/null | head -1

export PATH="$PATH:/mnt/c/Program Files/Docker/Docker/resources/bin"
docker.exe compose down
cmd.exe /c "rd /s /q world world_nether world_the_end"
sleep 2
[ -d world ] && { echo "WIPE FAILED: world still present"; exit 1; }
docker.exe compose up -d
echo "Wiped base worlds; restore any vanilla terrain you want back from the backup above."
