#!/bin/sh
# Cut the static Google Sans Flex instances in app/src/main/res/font from the official variable file.
#
#   tools/font-instances.sh path/to/GoogleSansFlex[GRAD,ROND,opsz,slnt,wdth,wght].ttf
#
# The variable file comes from github.com/google/fonts (ofl/googlesansflex, SIL OFL 1.1, no reserved font names).
# Needs fontTools (`pip install fonttools`). Static files draw the same on every phone and in Paparazzi, because
# nothing depends on the device applying variation axes at runtime.
set -eu
src=${1:?variable Google Sans Flex .ttf}
out=app/src/main/res/font
cut() { fonttools varLib.instancer "$src" "$@" slnt=0 --static -q -o "$out/$name.ttf"; }
for pair in 400:regular 500:medium 600:semibold 700:bold; do
    weight=${pair%%:*}
    name=google_sans_flex_${pair#*:};         cut opsz=18 wdth=100 wght="$weight" ROND=50
    name=google_sans_flex_display_${pair#*:}; cut opsz=48 wdth=100 wght="$weight" ROND=100
done
# Keep in step with CLOCK_WIDTH in Typography.kt.
name=google_sans_flex_clock; cut opsz=144 wdth=85 wght=400 ROND=100
