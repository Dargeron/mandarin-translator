#!/bin/sh
# Cuts the bundled fonts down to the letters that English and pinyin need.
# Needs: pip install fonttools. Usage: build_fonts.sh <empty work directory>
set -e
out="$(cd "$(dirname "$0")/../../app/src/main/res/font" && pwd)"
cd "$1"
base=https://raw.githubusercontent.com/google/fonts/main/ofl
curl -sfL "$base/literata/Literata%5Bopsz,wght%5D.ttf" -o literata.ttf
curl -sfL "$base/andika/Andika-Regular.ttf" -o andika.ttf

latin="U+0020-007E,U+00A0-017F,U+01CD-01DC,U+01F8-01F9,U+1E3F,U+2010-2015,U+2018-201E,U+2026,U+20AC,U+2212"
features="kern,liga,mark,mkmk,ccmp,locl,lnum,tnum,pnum"
fonttools varLib.instancer literata.ttf opsz=24 wght=420 -o regular.ttf
fonttools varLib.instancer literata.ttf opsz=24 wght=600 -o semibold.ttf
pyftsubset regular.ttf --unicodes="$latin" --layout-features="$features" --output-file="$out/literata.ttf"
pyftsubset semibold.ttf --unicodes="$latin" --layout-features="$features" --output-file="$out/literata_semibold.ttf"
pyftsubset andika.ttf --unicodes="U+0020-007E,U+00C0-017F,U+01CD-01DC,U+01F8-01F9,U+1E3F,U+2018-2019,U+2026" \
    --layout-features="kern,mark,mkmk,ccmp" --output-file=pinyin.ttf
# "Andika" is a reserved font name, which a modified font may not use.
python3 - "$out/pinyin.ttf" <<'PY'
import sys
from fontTools.ttLib import TTFont
font = TTFont("pinyin.ttf")
for record in font["name"].names:
    if record.nameID in (1, 3, 4, 6, 16):
        text = "InterpreterPinyin" if record.nameID == 6 else "Interpreter Pinyin"
        font["name"].setName(text, record.nameID, record.platformID, record.platEncID, record.langID)
font.save(sys.argv[1])
PY
