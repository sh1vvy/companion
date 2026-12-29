#!/bin/sh
# Cut the static Inter Tight instances in app/src/main/res/font from the google/fonts variable file.
#
#   tools/word-fonts.sh path/to/InterTight[wght].ttf
#
# It comes from github.com/google/fonts (ofl/intertight), SIL OFL 1.1 with no reserved font
# names, so cutting instances is allowed. Needs fontTools (`pip install fonttools`).
set -eu
inter=${1:?variable Inter Tight .ttf}
out=app/src/main/res/font
for pair in 300:light 400:regular 500:medium 600:semibold; do
    fonttools varLib.instancer "$inter" wght="${pair%%:*}" --static -q -o "$out/inter_tight_${pair#*:}.ttf"
done
