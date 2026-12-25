#!/usr/bin/env python3
"""Writes index.html from the real splash drawables. Run: python3 design/splash-motion-2026-12-25/make.py"""
import json
import pathlib
import xml.etree.ElementTree as ET

HERE = pathlib.Path(__file__).resolve().parent
RES = HERE.parents[1] / "app/src/main/res"
A = "{http://schemas.android.com/apk/res/android}"
AAPT = "{http://schemas.android.com/aapt}attr"

root = ET.parse(RES / "drawable-v31/splash_icon_motion.xml").getroot()
vector = root.find(AAPT).find("vector")


def svg(node):
    out = ""
    for child in node:
        get = lambda name, d="": child.get(A + name, d)
        if child.tag == "group":
            out += '<g data-name="%s" data-tx="%s" data-ty="%s" data-s="%s" data-px="%s" data-py="%s">%s</g>' % (
                get("name"), get("translateX", "0"), get("translateY", "0"), get("scaleX", "1"),
                get("pivotX", "0"), get("pivotY", "0"), svg(child))
        elif get("strokeColor"):
            out += ('<path data-name="%s" d="%s" fill="none" stroke="%s" stroke-width="%s" '
                    'stroke-linecap="round" pathLength="1"/>') % (
                get("name"), get("pathData"), get("strokeColor"), get("strokeWidth"))
        else:
            out += '<path d="%s" fill="%s"/>' % (get("pathData"), get("fillColor"))
    return out


runs = []
for target in root.findall("target"):
    after = 0
    for animator in target.iter("objectAnimator"):
        length = int(animator.get(A + "duration"))
        start = after + int(animator.get(A + "startOffset", "0"))
        after = start + length
        path = next(animator.iter("pathInterpolator")).get(A + "pathData")
        curve = [float(v) for v in path.split("C")[1].replace(",", " ").split()[:4]]
        for holder in animator.findall("propertyValuesHolder"):
            runs.append(dict(target=target.get(A + "name"), property=holder.get(A + "propertyName"),
                             start=start, length=length, curve=curve,
                             a=float(holder.get(A + "valueFrom")), b=float(holder.get(A + "valueTo"))))

brand = ET.parse(RES / "drawable/splash_brand.xml").getroot()
g = brand.find("group")
word = ('<svg class="brand" viewBox="0 0 16000 6400"><g transform="translate(%s %s)"><path fill="%s" d="%s"/></g></svg>') % (
    g.get(A + "translateX"), g.get(A + "translateY"), g.find("path").get(A + "fillColor"), g.find("path").get(A + "pathData"))

page = (HERE / "page.html").read_text()
page = page.replace("__MARK__", json.dumps(svg(vector))).replace("__RUNS__", json.dumps(runs)).replace("__BRAND__", json.dumps(word))
(HERE / "index.html").write_text(page)
