import sys
from PIL import Image, ImageDraw

# Round-panel check: screencap always returns the full 480x480 buffer, without the circular mask the
# physical panel applies. Anything in the corners is drawn by the app but has no pixel on the watch.
# usage: python circle_mask.py a.png [b.png ...]   -> writes a.round.png next to each input.

def mask(path):
    im = Image.open(path).convert("RGB")
    w, h = im.size
    cx, cy = w / 2.0, h / 2.0
    r = min(w, h) / 2.0
    m = Image.new("L", (w, h), 0)
    d = ImageDraw.Draw(m)
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=255)
    out = Image.composite(im, Image.new("RGB", (w, h), (12, 14, 18)), m)
    dst = path[:-4] + ".round.png" if path.lower().endswith(".png") else path + ".round.png"
    out.save(dst)
    print(dst)

for p in sys.argv[1:]:
    mask(p)
