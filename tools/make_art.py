"""Cuts the logo and button icons out of the PE32C reference screenshot (840 px wide)."""
import sys
from PIL import Image, ImageDraw

src = Image.open(sys.argv[1]).convert("RGB")
if src.width != 840:
    src = src.resize((840, round(src.height * 840 / src.width)), Image.LANCZOS)
out = sys.argv[2]

def key(box, lo, hi, feather=14):
    """Makes the dark background transparent, fading the crop edges."""
    im = src.crop(box).convert("RGBA")
    w, h = im.size
    px = im.load()
    for y in range(h):
        for x in range(w):
            r, g, b, _ = px[x, y]
            a = max(0.0, min(1.0, (max(r, g, b) - lo) / (hi - lo)))
            a *= min(1.0, min(x, y, w - 1 - x, h - 1 - y) / feather)
            px[x, y] = (r, g, b, int(a * 255))
    return im

head = key((60, 80, 780, 545), 35, 100)
# Blank the background stripes that fall inside the crop.
d = ImageDraw.Draw(head)
d.rectangle((0, 0, 190, 200), fill=(0, 0, 0, 0))
d.rectangle((520, 0, 720, 90), fill=(0, 0, 0, 0))
d.rectangle((520, 90, 720, 262), fill=(0, 0, 0, 0))
head.save(out + "/logo_header.webp", "WEBP", quality=86, method=6)
key((97, 672, 335, 872), 40, 110).save(out + "/ic_usb.webp", "WEBP", quality=86, method=6)
key((522, 682, 728, 845), 45, 120).save(out + "/ic_wifi.webp", "WEBP", quality=86, method=6)
key((165, 1086, 285, 1250), 45, 120).save(out + "/ic_bluetooth.webp", "WEBP", quality=86, method=6)
key((545, 1090, 705, 1248), 45, 120).save(out + "/ic_settings.webp", "WEBP", quality=86, method=6)

# Launcher icon: the chip and Wi-Fi mark on navy.
mark = key((298, 85, 542, 345), 35, 100, 4)
icon = Image.new("RGBA", (288, 288), (3, 8, 20, 255))
icon.alpha_composite(mark, ((288 - mark.width) // 2, (288 - mark.height) // 2))
icon.save(out + "/app_icon.webp", "WEBP", quality=86, method=6)
