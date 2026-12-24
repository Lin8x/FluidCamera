#!/usr/bin/env bash
# Tries the finished packages on clean systems, in containers: each has to start and pass `fluidcamera --check`,
# which records a second of made-up picture and sound and plays it back.
#   packaging/linux/try.sh [folder with the packages]
set -euo pipefail
dist="$(realpath "${1:-dist}")"
inside='
export DEBIAN_FRONTEND=noninteractive; f="$(ls /dist/FluidCamera-Linux-*."$1")"
apt-get update -qq >/dev/null
if [ "$1" = deb ]; then apt-get install -y -qq --no-install-recommends "$f" >/dev/null 2>&1; x=fluidcamera
else
  # What every desktop has and the bundles leave out on purpose.
  apt-get install -y -qq --no-install-recommends libgl1 libegl1 libfontconfig1 libharfbuzz0b libx11-6 libx11-xcb1 libxcb1 libdbus-1-3 libasound2t64 >/dev/null 2>&1
  if [ "$1" = tar.gz ]; then tar xzf "$f" -C /opt; x=/opt/FluidCamera/bin/fluidcamera; else x="$f --appimage-extract-and-run"; fi
fi
$x --version && $x --check 2>/tmp/err || { cat /tmp/err; exit 1; }'
for t in "ubuntu:24.04 deb" "ubuntu:26.04 deb" "debian:13 deb" "ubuntu:24.04 AppImage" "debian:13 AppImage" "ubuntu:26.04 tar.gz"; do
  read -r os kind <<<"$t"
  echo "== $kind on $os"
  docker run --rm --init -v "$dist:/dist:ro" "$os" bash -c "$inside" try "$kind"
done
echo "all packages work"
