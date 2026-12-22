#!/bin/sh
# build.sh <scratch folder>: measures the chosen hero, writes the figures into measured.js and the done pictures into shots/.
cd "$(dirname "$0")/.." && T="$1"
python3 tools/measure.py "$T" ambient tide,monsoon,marigold,comet,orbit,kite,lowres,show,none,long,word,ml,ar,ja,hi > "$T/m1.txt"; cat "$T/m1.txt"
python3 - "$T/m1.txt" <<'P'
import re, json, sys
N = dict(tide='Wide logo, dark picture', monsoon='Navy logo, white picture', marigold='Tall logo, busy picture', comet='Black logo, a face', orbit='Round first letter', kite='Upright poster', lowres='Small frame', show='In progress', none='No match', long='Long name', word='One word', ml='Malayalam', ar='Arabic, mirrored', ja='Japanese', hi='Hindi')
rows = []
for l in open(sys.argv[1]).read().splitlines()[1:]:
    a, b, c = l.split('|'); k, *v = a.split(); e = [float(x) for x in re.findall(r'([\d.]+)@', b)] + [float(re.search(r'play ([\d.]+)', b).group(1))]
    if k == 'monsoon': e = e[1:]
    rows.append([N[k], *v, f'{min(e)} to {max(e)}', 'none' if k == 'none' else c.strip()])
open('measured.js', 'w').write('window.MEASURED=' + json.dumps(rows) + ';\n')
P
for s in tide.q monsoon.q marigold.q comet.m quiet.q kite.q lowres.q none.1 show.q long.q ml.q ar.q hi.F long.F monsoon.g; do
  p=${s%.*}; o=${s#*.}; tools/shot.sh "file://$PWD/shot.html?list=ambient.$s" "$T/s.png"; python3 -c "from PIL import Image; Image.open('$T/s.png').convert('RGB').save('shots/$p-$o.jpg', quality=90)"
done
