#!/usr/bin/env bash
# Makes icons.ttf and ../qml/Icons.js from Google's Material Symbols (Rounded), Apache-2.0: only the
# icons listed here, about 10 kB instead of 15 MB. Needs python3-fonttools.
#   ./make-icons.sh MaterialSymbolsRounded.ttf MaterialSymbolsRounded.codepoints
# Both files: https://github.com/google/material-design-icons/tree/master/variablefont
set -euo pipefail
cd "$(dirname "$0")"
icons=(add add_photo_alternate arrow_back aspect_ratio auto_awesome cameraswitch check close content_copy crop
  delete drive_file_move edit error filter_frames flip folder folder_open grid_on hide_source high_quality info
  keyboard light_mode lock mic mic_off minimize more_horiz open_in_new pause photo_camera photo_library
  picture_as_pdf picture_in_picture play_arrow qr_code_2 rotate_right schedule settings shield text_fields
  timelapse timer tune videocam videocam_off)
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
codes=""
{
  echo ".pragma library"
  echo "// Made by linux/assets/make-icons.sh. Names from Material Symbols."
  echo "const map = {"
  for i in "${icons[@]}"; do
    c="$(awk -v n="$i" '$1 == n {print $2}' "$2")"; [[ -n "$c" ]] || { echo "no icon $i" >&2; exit 1; }
    codes+="${codes:+,}U+$c"
    echo "    $i: \"\\u$c\","
  done
  echo "}"
} >../qml/Icons.js
python3 -m fontTools.varLib.instancer "$1" FILL=0 GRAD=0 opsz=24 wght=400 -o "$tmp/i.ttf" --quiet
python3 -m fontTools.subset "$tmp/i.ttf" --unicodes="$codes" --layout-features= --no-hinting --desubroutinize \
  --name-IDs=0,1,2,13,14 --output-file=icons.ttf
ls -l icons.ttf
