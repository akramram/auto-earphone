"""Crops full app screenshots (720x1475) into the three how-to images: python3 art/shots.py shizuku.png pilih.png siap.png"""
import sys
from pathlib import Path
from PIL import Image

out = Path(__file__).parent.parent / "site/img"
for name, top, src in zip(("shizuku", "pilih", "siap"), (0, 560, 0), sys.argv[1:], strict=True):
    im = Image.open(src).convert("RGB")
    im = im.resize((720, round(im.height * 720 / im.width)), Image.LANCZOS)
    im.crop((0, top, 720, top + 780)).resize((540, 585), Image.LANCZOS).save(out / f"{name}.webp", quality=80, method=6)
