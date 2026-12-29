#!/bin/sh
# Cut the static Inter Tight instances in app/src/main/res/font used by the clock gallery.
#
#   tools/clock-font-instances.sh path/to/InterTight[wght].ttf
#
# The variable file comes from github.com/google/fonts (ofl/intertight; SIL OFL 1.1, no reserved
# font names). Needs fontTools (`pip install fonttools`). Static files draw the same on every phone and in Paparazzi.
set -eu
inter=${1:?variable Inter Tight .ttf}
out=app/src/main/res/font
for pair in 200:extralight 300:light 500:medium 600:semibold 800:extrabold 900:black; do
    fonttools varLib.instancer "$inter" wght="${pair%%:*}" --static -q -o "$out/inter_tight_${pair#*:}.ttf"
done
