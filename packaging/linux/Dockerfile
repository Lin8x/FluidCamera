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
      libgl1-mesa-dri fonts-noto-core tesseract-ocr imagemagick python3-fonttools python3-gi gir1.2-glib-2.0 procps patchelf \
  && rm -rf /var/lib/apt/lists/*
