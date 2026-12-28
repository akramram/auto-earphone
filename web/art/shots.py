"""Crops raw 1440x3120 emulator captures into the three how-to images: python3 art/shots.py shizuku.png pilih.png siap.png

shizuku: SHIZUKU_STOPPED, first page. pilih: ROUTING, scrolled to the bottom. siap: OFF, first page.
"""
import sys
from pathlib import Path
from PIL import Image

out = Path(__file__).parent.parent / "site/img"
# top: where each crop starts, in a 720px wide shot with the status bar removed
for name, top, src in zip(("shizuku", "pilih", "siap"), (235, 400, 70), sys.argv[1:]):
    im = Image.open(src).convert("RGB")
    im = im.crop((0, 150, im.width, im.height - 90))
    im = im.resize((720, round(im.height * 720 / im.width)), Image.LANCZOS)
    im = im.crop((0, top, 720, top + 780)).resize((540, 585), Image.LANCZOS)
    if name == "shizuku":  # paint over what is left of the art above the button
        im.paste(im.crop((0, 14, 540, 15)).resize((540, 14)), (0, 0))
    im.save(out / f"{name}.webp", quality=80, method=6)
