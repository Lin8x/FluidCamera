Libraries that come with FluidCamera for Windows

FluidCamera itself is Apache-2.0. These libraries are separate files next to it, unchanged from
their makers. You can replace any of them with your own build.

  Qt 6                                LGPL-3.0 (LGPL-3.txt, GPL-3.txt)  https://download.qt.io/official_releases/qt/
  GStreamer and its plugins           LGPL-2.1 (LGPL-2.1.txt)           https://gstreamer.freedesktop.org/src/
  FFmpeg (avcodec, avformat, ...)     LGPL-2.1 (LGPL-2.1.txt)           https://ffmpeg.org/releases/
  GLib, gettext's intl                LGPL-2.1 (LGPL-2.1.txt)           https://download.gnome.org/sources/glib/
  libvpx (inside gstvpx.dll)          BSD (libvpx.txt)                  https://chromium.googlesource.com/webm/libvpx
  Opus                                BSD (opus.txt)                    https://opus-codec.org
  Orc                                 BSD (orc.txt)                     https://gstreamer.freedesktop.org/src/orc/
  libpng                              libpng license (libpng.txt)       http://www.libpng.org
  libjpeg-turbo                       IJG and BSD (libjpeg-turbo.txt)   https://libjpeg-turbo.org
  zlib                                zlib license (zlib.txt)           https://zlib.net
  bzip2                               BSD-style (bzip2.txt)             https://sourceware.org/bzip2/
  libffi                              MIT (libffi.txt)                  https://sourceware.org/libffi/
  PCRE2                               BSD (pcre2.txt)                   https://www.pcre.org
  Microsoft Visual C++ runtime        Microsoft's redistributable terms

The build recipes and exact versions of GStreamer and the libraries it uses are in
https://gitlab.freedesktop.org/gstreamer/cerbero at the matching GStreamer version (1.28.10).
The Rust crates in the program are listed in Cargo.lock at https://github.com/Lin8x/FluidCamera,
under MIT, Apache-2.0 or similar licenses.
