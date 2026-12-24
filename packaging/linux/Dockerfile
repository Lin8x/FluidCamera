# The build and test environment for FluidCamera on Linux (used by scripts/build.sh linux --container and CI).
#   docker build --build-arg BASE=ubuntu:26.04 -t fluidcamera-build:26.04 packaging/linux
# Release files are built on ubuntu:24.04, so they run on that and everything newer.
ARG BASE=ubuntu:24.04
FROM ${BASE}
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
      build-essential ca-certificates curl git jq pkg-config file xz-utils zsync desktop-file-utils appstream \
      qt6-base-dev qt6-base-dev-tools qt6-declarative-dev qt6-declarative-dev-tools qt6-tools-dev-tools \
      qt6-shadertools-dev libgl-dev libqt6opengl6-dev \
      libgstreamer1.0-dev libgstreamer-plugins-base1.0-dev \
      gstreamer1.0-tools gstreamer1.0-plugins-base gstreamer1.0-plugins-good gstreamer1.0-plugins-bad \
      gstreamer1.0-plugins-ugly gstreamer1.0-pipewire \
      qml6-module-qtqml qml6-module-qtqml-models qml6-module-qtqml-workerscript qml6-module-qtquick \
      qml6-module-qtquick-window qml6-module-qtquick-templates qml6-module-qtquick-controls \
      qml6-module-qtquick-layouts qml6-module-qtquick-dialogs qml6-module-qtquick-shapes qml6-module-qt-labs-folderlistmodel \
      libqt6svg6 qt6-wayland \
      xvfb xauth xdotool openbox x11-utils dbus dbus-x11 pipewire wireplumber v4l-utils \
      libgl1-mesa-dri fonts-noto-core tesseract-ocr imagemagick python3-fonttools python3-gi gir1.2-glib-2.0 procps patchelf squashfs-tools dpkg-dev \
  && rm -rf /var/lib/apt/lists/*
# What an AppImage starts with, pinned by checksum.
ARG RUNTIME=20251108
RUN case "$(dpkg --print-architecture)" in \
      amd64) a=x86_64; h=2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d ;; \
      arm64) a=aarch64; h=00cbdfcf917cc6c0ff6d3347d59e0ca1f7f45a6df1a428a0d6d8a78664d87444 ;; \
    esac \
  && curl -fsSL -o /opt/appimage-runtime "https://github.com/AppImage/type2-runtime/releases/download/$RUNTIME/runtime-$a" \
  && echo "$h  /opt/appimage-runtime" | sha256sum -c -
ENV LC_ALL=C.UTF-8
