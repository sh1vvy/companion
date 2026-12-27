#!/bin/sh
# Cut the static Inter Tight and Space Grotesk instances in app/src/main/res/font from the google/fonts variable files.
#
#   tools/word-fonts.sh path/to/InterTight[wght].ttf path/to/SpaceGrotesk[wght].ttf
#
# Both come from github.com/google/fonts (ofl/intertight, ofl/spacegrotesk), SIL OFL 1.1 with no reserved font
# names, so cutting instances is allowed. Needs fontTools (`pip install fonttools`).
set -eu
inter=${1:?variable Inter Tight .ttf}
grotesk=${2:?variable Space Grotesk .ttf}
out=app/src/main/res/font
for pair in 300:light 400:regular 500:medium 600:semibold; do
    fonttools varLib.instancer "$inter" wght="${pair%%:*}" --static -q -o "$out/inter_tight_${pair#*:}.ttf"
done
for pair in 400:regular 500:medium; do
    fonttools varLib.instancer "$grotesk" wght="${pair%%:*}" --static -q -o "$out/space_grotesk_${pair#*:}.ttf"
done
