#!/usr/bin/env python3
"""Merge a section of translations into site/i18n/<tag>.json (keeps en.json key order).
Usage: i18n_merge.py <tag> <file.json>   file = {"section": {"key": "text"}, "ld.key": "text"}"""
import json, sys
from pathlib import Path
I18N = Path(__file__).resolve().parents[2] / "site" / "i18n"
def load(t): return json.loads((I18N / f"{t}.json").read_text(encoding="utf8"))
tag, src = sys.argv[1], sys.argv[2]
en, cat, add = load("en"), load(tag), json.loads(Path(src).read_text(encoding="utf8"))
for k, v in add.items():
    if isinstance(v, dict):
        assert set(v) <= set(en.get(k, {})), (tag, k, set(v) - set(en.get(k, {})))
        cat.setdefault(k, {}).update(v)
    else:
        assert k in en, k
        cat[k] = v
def order(c, e):
    out = {}
    for k in e:
        if k in c:
            out[k] = order(c[k], e[k]) if isinstance(e[k], dict) else c[k]
    for k in c:
        if k not in out: out[k] = c[k]
    return out
(I18N / f"{tag}.json").write_text(json.dumps(order(cat, en), indent=2, ensure_ascii=False) + "\n", encoding="utf8")
