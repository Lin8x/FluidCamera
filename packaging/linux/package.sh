#!/usr/bin/env bash
# Turns a built FluidCamera into its Linux packages. scripts/build.sh linux runs this; it needs the tools in
# packaging/linux/Dockerfile.
#   packaging/linux/package.sh <binary> <output folder> [signature of the binary]
# Makes FluidCamera-Linux-<arch>.deb, .AppImage and .tar.gz. The .deb uses the system's Qt and GStreamer; the
# other two bring their own.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; root="$(cd "$here/../.." && pwd)"
bin="$(realpath "$1")"; mkdir -p "$2"; out="$(realpath "$2")"; sig="${3:+$(realpath "$3")}"
version="$(tr -d ' \n' <"$root/VERSION")"
arch="$(dpkg --print-architecture)"
id=io.github.lin8x.fluidcamera
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
epoch="${SOURCE_DATE_EPOCH:-$(git -C "$root" log -1 --format=%ct 2>/dev/null || date +%s)}"; export SOURCE_DATE_EPOCH="$epoch"

common() { # the files every package has, under $1
  install -Dm755 "$bin" "$1/bin/fluidcamera"
  install -Dm644 "$here/$id.desktop" "$1/share/applications/$id.desktop"
  install -Dm644 "$root/docs/images/logo.svg" "$1/share/icons/hicolor/scalable/apps/$id.svg"
  mkdir -p "$1/share/metainfo"
  sed "s/@VERSION@/$version/; s/@DATE@/$(date -u -d "@$epoch" +%F)/" "$here/$id.metainfo.xml" >"$1/share/metainfo/$id.metainfo.xml"
  install -Dm644 "$root/LICENSE" "$1/share/doc/fluidcamera/LICENSE"
  install -Dm644 "$root/NOTICE" "$1/share/doc/fluidcamera/NOTICE"
  [[ -z "$sig" ]] || install -Dm644 "$sig" "$1/share/fluidcamera/fluidcamera.asc"
}

deb() {
  local d="$work/deb"
  common "$d/usr"
  mv "$d/usr/share/doc/fluidcamera/LICENSE" "$d/usr/share/doc/fluidcamera/copyright"
  mkdir -p "$d/DEBIAN" "$work/debian"; echo "Source: fluidcamera" >"$work/debian/control"
  local libs; libs="$(cd "$work" && dpkg-shlibdeps -O --ignore-missing-info "$d/usr/bin/fluidcamera" 2>/dev/null | sed 's/^shlibs:Depends=//' |
    sed -E 's/\b([a-z0-9.+-]+)t64( \([^)]*\))?/\1t64\2 | \1\2/g')" # Ubuntu 24.04 calls some libraries …t64, newer systems don't
  cat >"$d/DEBIAN/control" <<C
Package: fluidcamera
Version: $version
Architecture: $arch
Maintainer: Lin8x <lin8x.github@gmail.com>
Installed-Size: $(du -sk "$d/usr" | cut -f1)
Section: video
Priority: optional
Homepage: https://github.com/Lin8x/FluidCamera
Depends: $libs, qml6-module-qtquick, qml6-module-qtquick-window, qml6-module-qtquick-templates, qml6-module-qtquick-dialogs, qml6-module-qtquick-shapes, qml6-module-qtquick-controls, qml6-module-qtquick-layouts, qml6-module-qtqml, qml6-module-qtqml-models, qml6-module-qtqml-workerscript, qml6-module-qt-labs-folderlistmodel, qt6-svg-plugins | libqt6svg6, gstreamer1.0-plugins-base, gstreamer1.0-plugins-good, gstreamer1.0-plugins-bad
Recommends: gstreamer1.0-plugins-ugly, gstreamer1.0-pipewire, qt6-wayland, tesseract-ocr, fonts-noto-core, pkexec | policykit-1
Description: private camera for photos, videos and scans
 FluidCamera takes photos and videos with any webcam and keeps them on this
 computer. No accounts, no tracking, and no network use except checking for
 updates.
C
  find "$d" -exec touch -h -d "@$epoch" {} +
  dpkg-deb --root-owner-group -Zxz --build "$d" "$out/FluidCamera-Linux-$arch.deb" >/dev/null
}

# Libraries every Linux desktop has, or that must match its drivers and sound server (from the AppImage excludelist).
# libOpenGL is included: it only hands calls on to the system's libGLdispatch, and not every desktop has it.
skip='^(ld-linux.*|lib(c|m|dl|rt|pthread|resolv|util|nsl|anl|BrokenLocale)\.so.*|libstdc\+\+\.so.*|libgcc_s\.so.*|libGL.*|libEGL.*|libGLX.*|libGLdispatch.*|libGLESv2.*|libgbm.*|libdrm.*|libva.*|libvdpau.*|libX11\.so.*|libX11-xcb.*|libxcb\.so.*|libwayland-.*|libasound.*|libpipewire.*|libjack.*|libfontconfig.*|libfreetype.*|libharfbuzz\.so.*|libz\.so.*|libexpat.*|libgpg-error.*|libp11-kit.*|libuuid.*|libudev.*|libsystemd.*|libdbus-1.*)$'
bundle() { # a self-contained tree in $1
  local d="$1" l; l="$(dirname "$(gcc -print-file-name=libQt6Core.so.6)")"; l="$(realpath "$l")"
  local qt="$l/qt6" gst="$l/gstreamer-1.0"
  common "$d"
  mkdir -p "$d/lib/qt6/plugins" "$d/lib/qt6/qml" "$d/lib/gstreamer-1.0"
  local p
  for p in platforms/libqxcb.so platforms/libqoffscreen.so platforms/libqwayland*.so platformthemes/libqxdgdesktopportal.so imageformats/libqjpeg.so imageformats/libqsvg.so iconengines xcbglintegrations tls/libqopensslbackend.so wayland-shell-integration wayland-graphics-integration-client wayland-decoration-client; do
    for f in "$qt"/plugins/$p; do [[ -e "$f" ]] && { mkdir -p "$d/lib/qt6/plugins/$(dirname "$p")"; cp -rL "$f" "$d/lib/qt6/plugins/$(dirname "$p")/"; }; done
  done
  for p in QtQml QtQuick/Window QtQuick/Templates QtQuick/Dialogs QtQuick/Shapes QtQuick/Layouts QtQuick/Controls QtCore Qt/labs/folderlistmodel; do
    [[ -d "$qt/qml/$p" ]] && { mkdir -p "$d/lib/qt6/qml/$(dirname "$p")"; cp -rL "$qt/qml/$p" "$d/lib/qt6/qml/$(dirname "$p")/"; }
  done
  # The plain style is all that the file pickers need.
  rm -rf "$d"/lib/qt6/qml/QtQuick/Controls/{Material,Imagine,Universal,Fusion,designer} "$d"/lib/qt6/qml/QtQuick/Dialogs/quickimpl/qml/+{Material,Imagine,Universal,Fusion}
  cp -L "$qt"/qml/QtQuick/{qmldir,*.so,*.qmltypes} "$d/lib/qt6/qml/QtQuick/"
  # No AAC: its only free decoder is under the GPL, and an encoder without a decoder would make recordings that
  # stay silent here. Without one FluidCamera records Opus sound, which these copies can write and play.
  for p in app autodetect audioconvert audioparsers audioresample coreelements deinterlace isomp4 jpeg level matroska multifile ogg opus opusparse playback png pulseaudio typefindfunctions videoconvertscale videofilter video4linux2 videoparsersbad videotestsrc audiotestsrc volume vorbis vpx openh264 va nvcodec pipewire imagefreeze; do
    [[ -f "$gst/libgst$p.so" ]] && cp -L "$gst/libgst$p.so" "$d/lib/gstreamer-1.0/"
  done
  cp -L "$(find /usr/lib /usr/libexec -name gst-plugin-scanner | head -1)" "$d/lib/gstreamer-1.0/"
  local more=1 f n
  while (( more )); do
    more=0
    while read -r n f; do
      [[ "$n" =~ $skip || -e "$d/lib/$n" ]] && continue
      cp -L "$f" "$d/lib/$n"; more=1
    done < <(find "$d" -type f \( -name '*.so*' -o -perm -u+x \) -exec ldd {} + 2>/dev/null | awk '$2 == "=>" && $3 ~ /^\// {print $1, $3}' | sort -u)
  done
  find "$d/lib" -type f \( -name '*.so*' -o -name gst-plugin-scanner \) | while read -r f; do
    chmod u+w "$f"
    strip --strip-unneeded "$f" 2>/dev/null || true
    patchelf --set-rpath "\$ORIGIN/$(realpath --relative-to="$(dirname "$f")" "$d/lib")" "$f"
  done
  # The program itself isn't touched: its own signature has to stay valid. It is linked to look in ../lib.
  printf '[Paths]\nPrefix = ..\nPlugins = lib/qt6/plugins\nQmlImports = lib/qt6/qml\n' >"$d/bin/qt.conf"
  echo "$version" >"$d/share/fluidcamera-bundle"
}

deb
tree="$work/FluidCamera"
bundle "$tree"
install -Dm644 /dev/null "$tree/share/fluidcamera/tarball"
find "$tree" -exec touch -h -d "@$epoch" {} +
tar -C "$work" --sort=name --owner=0 --group=0 --numeric-owner --mtime="@$epoch" -c FluidCamera | gzip -9n >"$out/FluidCamera-Linux-$arch.tar.gz"

app="$work/AppDir"; mkdir -p "$app"
rm "$tree/share/fluidcamera/tarball"; mv "$tree" "$app/usr"
ln -s usr/bin/fluidcamera "$app/AppRun"
ln -s "usr/share/applications/$id.desktop" "$app/$id.desktop"
ln -s "usr/share/icons/hicolor/scalable/apps/$id.svg" "$app/$id.svg"
ln -s "$id.svg" "$app/.DirIcon"
runtime="${APPIMAGE_RUNTIME:-/opt/appimage-runtime}"
mksquashfs "$app" "$work/fs" -root-owned -noappend -comp zstd -Xcompression-level 19 -quiet -no-progress >/dev/null
cat "$runtime" "$work/fs" >"$out/FluidCamera-Linux-$arch.AppImage"; chmod 755 "$out/FluidCamera-Linux-$arch.AppImage"
ls -l "$out" | awk 'NR > 1 {printf "  %-36s %6.1f MB\n", $9, $5 / 1048576}'
