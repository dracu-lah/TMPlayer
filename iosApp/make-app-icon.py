#!/usr/bin/env python3
"""Generates the iOS and iPadOS AppIcon asset catalog (AppIcon.png and AppIcon-tinted.png).

Uses the C01 Cool Slate and Sky full-bleed specification (Balanced preset: translate(51.2, 48)
scale(0.90) on the 1024x1024 canvas), giving a matched 12.5% concentric slate margin inside Apple's
continuous superellipse mask. Both PNGs are 24-bit opaque RGB without metadata timestamps.

Run from the repository root:

    python3 iosApp/make-app-icon.py
"""

import json
import pathlib
import subprocess
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
ICONSET = ROOT / "iosApp/TMPlayer/Assets.xcassets/AppIcon.appiconset"
SIZE = 1024

IOS_BLEED_SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="2048" height="2048">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#3B4256"/>
      <stop offset="100%" stop-color="#2A3040"/>
    </linearGradient>
  </defs>
  <rect width="1024" height="1024" fill="url(#bg)"/>
  <path fill="#0E1016" d="M512,118.2 C767.6,118.2 845,130.8 873.8,159.6 C897.2,183 897.2,249.6 897.2,409.8 C897.2,570 897.2,636.6 873.8,660 C845,688.8 767.6,701.4 512,701.4 C256.4,701.4 179,688.8 150.2,660 C126.8,636.6 126.8,570 126.8,409.8 C126.8,249.6 126.8,183 150.2,159.6 C179,130.8 256.4,118.2 512,118.2 Z"/>
  <path fill="#FFFFFF" d="M641.13,423.38 C635.53,444.65 609.07,459.69 556.15,489.75 C504.99,518.82 479.41,533.35 458.8,527.51 C450.27,525.09 442.51,520.51 436.25,514.19 C421.1,498.9 421.1,469.26 421.1,409.98 C421.1,350.7 421.1,321.06 436.25,305.77 C442.51,299.46 450.27,294.87 458.8,292.45 C479.41,286.61 504.99,301.14 556.15,330.21 C609.07,360.27 635.53,375.31 641.13,396.58 C643.44,405.36 643.44,414.6 641.13,423.38 Z"/>
  <path fill="#FFFFFF" fill-opacity="0.23" d="M623.6,804.9 H834.2 A20.7,20.7 0 0 1 834.2,846.3 H623.6 A20.7,20.7 0 0 1 623.6,804.9 Z"/>
  <path fill="#38B6FF" d="M189.8,804.9 H623.6 A20.7,20.7 0 0 1 623.6,846.3 H189.8 A20.7,20.7 0 0 1 189.8,804.9 Z"/>
  <path fill="#FFFFFF" d="M551.6,825.6 A72,72 0 1 1 695.6,825.6 A72,72 0 1 1 551.6,825.6 Z"/>
</svg>
"""

IOS_TINTED_SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="2048" height="2048">
  <rect width="1024" height="1024" fill="#000000"/>
  <path fill="#FFFFFF" fill-rule="evenodd" d="M512,118.2 C767.6,118.2 845,130.8 873.8,159.6 C897.2,183 897.2,249.6 897.2,409.8 C897.2,570 897.2,636.6 873.8,660 C845,688.8 767.6,701.4 512,701.4 C256.4,701.4 179,688.8 150.2,660 C126.8,636.6 126.8,570 126.8,409.8 C126.8,249.6 126.8,183 150.2,159.6 C179,130.8 256.4,118.2 512,118.2 Z M641.13,423.38 C643.44,414.6 643.44,405.36 641.13,396.58 C635.53,375.31 609.07,360.27 556.15,330.21 C504.99,301.14 479.41,286.61 458.8,292.45 C450.27,294.87 442.51,299.46 436.25,305.77 C421.1,321.06 421.1,350.7 421.1,409.98 C421.1,469.26 421.1,498.9 436.25,514.19 C442.51,520.51 450.27,525.09 458.8,527.51 C479.41,533.35 504.99,518.82 556.15,489.75 C609.07,459.69 635.53,444.65 641.13,423.38 Z"/>
  <path fill="#FFFFFF" d="M189.8,804.9 H515.6 A20.7,20.7 0 0 1 515.6,846.3 H189.8 A20.7,20.7 0 0 1 189.8,804.9 Z"/>
  <path fill="#FFFFFF" fill-opacity="0.45" d="M731.6,804.9 H834.2 A20.7,20.7 0 0 1 834.2,846.3 H731.6 A20.7,20.7 0 0 1 731.6,804.9 Z"/>
  <path fill="#FFFFFF" d="M551.6,825.6 A72,72 0 1 1 695.6,825.6 A72,72 0 1 1 551.6,825.6 Z"/>
</svg>
"""


def render_svg(svg_text: str, background: str, target: pathlib.Path) -> None:
    with tempfile.TemporaryDirectory() as folder:
        source = pathlib.Path(folder) / "icon.svg"
        source.write_text(svg_text)
        subprocess.run(
            [
                "magick",
                str(source),
                "-background",
                background,
                "-flatten",
                "-alpha",
                "off",
                "-resize",
                f"{SIZE}x{SIZE}!",
                "-strip",
                "-depth",
                "8",
                "-define",
                "png:exclude-chunks=date,time",
                f"PNG24:{target}",
            ],
            check=True,
        )


def main() -> None:
    ICONSET.mkdir(parents=True, exist_ok=True)
    render_svg(IOS_BLEED_SVG, "#33394B", ICONSET / "AppIcon.png")
    render_svg(IOS_TINTED_SVG, "#000000", ICONSET / "AppIcon-tinted.png")
    universal = {"idiom": "universal", "platform": "ios", "size": f"{SIZE}x{SIZE}"}
    contents = {
        "images": [
            {**universal, "filename": "AppIcon.png"},
            {
                **universal,
                "filename": "AppIcon-tinted.png",
                "appearances": [{"appearance": "luminosity", "value": "tinted"}],
            },
        ],
        "info": {"author": "xcode", "version": 1},
    }
    (ICONSET / "Contents.json").write_text(json.dumps(contents, indent=2) + "\n")
    catalog = ICONSET.parent / "Contents.json"
    catalog.write_text(json.dumps({"info": {"author": "xcode", "version": 1}}, indent=2) + "\n")
    print(f"Wrote {ICONSET.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
