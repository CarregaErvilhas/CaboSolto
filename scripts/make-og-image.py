#!/usr/bin/env python3
"""Draw the link-preview images (site/og-pt.png and site/og-en.png, 1200x630).

    python3 scripts/make-og-image.py [--chromium PATH]

Chat apps and social networks show them when someone shares a page (the
og:image tags that build-site.py writes). Run it by hand when the mascot or the
text changes and commit the result: the build only copies the files. Stdlib
only, plus a Chromium binary to rasterise (--chromium, $CHROMIUM or `chromium`).
"""
from __future__ import annotations

import argparse
import os
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
W, H = 1200, 630

TEXT = {
    "pt": ("pt-PT", "Dá uma volta pelos postos a que <mark>falta uma foto.</mark>"),
    "en": ("en", "Take a trip past chargers that <mark>need a photo.</mark>"),
}


def page(lang: str) -> str:
    html_lang, headline = TEXT[lang]
    font = (ROOT / "brand/fonts/nunito-latin.woff2").as_uri()
    mascot = (ROOT / "brand/grupo/cabosolto.svg").as_uri()
    return f"""<!DOCTYPE html><html lang="{html_lang}"><meta charset="utf-8"><style>
@font-face {{ font-family: Nunito; src: url("{font}") format("woff2"); font-weight: 400 900; }}
html, body {{ margin: 0; width: {W}px; height: {H}px; overflow: hidden; background: #f6faf9; }}
body {{ position: relative; font-family: Nunito, sans-serif; color: #0f172a; }}
.disc {{ position: absolute; left: 30px; top: 105px; width: 420px; height: 420px; border-radius: 50%; background: #ccfbf1; }}
.mascot {{ position: absolute; left: 84px; top: 130px; width: 312px; height: 360px; }}
.txt {{ position: absolute; left: 490px; top: 0; width: 650px; height: {H}px; display: flex; flex-direction: column; justify-content: center; }}
.name {{ font-size: 42px; font-weight: 900; color: #0f5c59; }}
h1 {{ font-size: 62px; line-height: 1.1; font-weight: 900; letter-spacing: -1px; margin: 22px 0 28px; }}
mark {{ color: inherit; background: linear-gradient(transparent 55%, #fde047 55%); }}
p {{ margin: 0; font-size: 26px; font-weight: 800; color: #475569; }}
p b {{ color: #0f766e; }}
</style><body><div class="disc"></div><img class="mascot" src="{mascot}" alt="">
<div class="txt"><div class="name">Cabo Solto</div><h1>{headline}</h1>
<p><b>cabosolto.ocarroeletrico.com</b><br>Caça aos Postos</p></div></body></html>"""


def draw(chromium: str, lang: str) -> None:
    out = ROOT / "site" / f"og-{lang}.png"
    with tempfile.TemporaryDirectory() as tmp:
        src = Path(tmp) / "og.html"
        shot = Path(tmp) / "og.png"
        src.write_text(page(lang), encoding="utf-8")
        subprocess.run(
            [chromium, "--headless", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
             f"--user-data-dir={tmp}/profile", f"--window-size={W},{H}", f"--screenshot={shot}", src.as_uri()],
            check=True, timeout=60, stderr=subprocess.DEVNULL,
        )
        size = struct.unpack(">II", shot.read_bytes()[16:24])
        if size != (W, H):
            raise SystemExit(f"error: {lang} image is {size[0]}x{size[1]}, expected {W}x{H}")
        shutil.copyfile(shot, out)
    print(f"ok: {out.relative_to(ROOT)}")


def main() -> int:
    ap = argparse.ArgumentParser(description="Draw the link-preview images.")
    ap.add_argument("--chromium", default=os.environ.get("CHROMIUM", "chromium"))
    chromium = shutil.which(ap.parse_args().chromium)
    if not chromium:
        print("error: no Chromium found; pass --chromium PATH or set $CHROMIUM", file=sys.stderr)
        return 1
    for lang in TEXT:
        draw(chromium, lang)
    return 0


if __name__ == "__main__":
    sys.exit(main())
