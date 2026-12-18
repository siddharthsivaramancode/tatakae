#!/usr/bin/env bash
# ./render.sh <scale%> <samples> <outdir>
B="/c/Program Files/Blender Foundation/Blender 5.3/blender.exe"; O="${3:-out}"; mkdir -p "$O"
for n in paths wall figure; do
  "$B" -b --factory-startup -P scenes.py -- $n "$(cygpath -m "$(realpath "$O")")/$n.png" $1 $2 2>&1 | grep -iE "error|Traceback|line [0-9]" | head -4
  f=0; [ $n = figure ] || f=.35
  uv run -q --no-project --with pillow --with numpy python grade.py "$O/$n.png" "$O/$n.webp" $f
done
uv run -q --no-project --with pillow python -c "
import sys;from PIL import Image;S=sys.argv[1]+'/'
a=[Image.open(S+n+'.webp').resize(z) for n,z in (('paths',(540,720)),('wall',(540,720)),('figure',(540,540)))]
c=Image.new('RGB',(1640,720));[c.paste(i,(k*550,0)) for k,i in enumerate(a)];c.paste(a[2].resize((96,96)),(1110,580));c.save(S+'sheet.png')" "$O"
