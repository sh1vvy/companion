#!/bin/sh
# Cut the static Inter Tight and Space Grotesk instances in app/src/main/res/font used by the clock gallery.
#
#   tools/clock-font-instances.sh path/to/InterTight[wght].ttf path/to/SpaceGrotesk[wght].ttf
#
# The variable files come from github.com/google/fonts (ofl/intertight, ofl/spacegrotesk; SIL OFL 1.1, no reserved
# font names). Needs fontTools (`pip install fonttools`). Static files draw the same on every phone and in Paparazzi.
set -eu
inter=${1:?variable Inter Tight .ttf}
grotesk=${2:?variable Space Grotesk .ttf}
out=app/src/main/res/font
for pair in 200:extralight 300:light 500:medium 600:semibold 800:extrabold 900:black; do
    fonttools varLib.instancer "$inter" wght="${pair%%:*}" --static -q -o "$out/inter_tight_${pair#*:}.ttf"
done
for pair in 400:regular 500:medium; do
    fonttools varLib.instancer "$grotesk" wght="${pair%%:*}" --static -q -o "$out/space_grotesk_${pair#*:}.ttf"
done
