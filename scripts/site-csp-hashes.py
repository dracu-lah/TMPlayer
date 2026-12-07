#!/usr/bin/env python3
"""Lists the site's inline scripts and their CSP hashes, and checks vercel.json carries them.

The site sends a Content-Security-Policy-Report-Only header (site/vercel.json) so an enforcing
policy can be tried without breaking a page. Its script-src allows the site's own files and the
inline scripts by hash: the head script in Base.astro (theme, notice, support ladder) and the
download page's tab chooser. Data blocks (JSON-LD, tm-strings, tm-langs) are not run, so they
need no hash. Editing an inline script changes its hash: run this after `pnpm -C site build`.

Usage: scripts/site-csp-hashes.py [--check]
  without --check: prints each distinct inline script with its hash and the pages it is on
  --check: fails when a hash in the build is missing from vercel.json's policy
"""

import base64
import hashlib
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

SITE = Path(__file__).resolve().parent.parent / "site"
DIST = SITE / "dist"
SCRIPT = re.compile(r"<script(?P<attrs>[^>]*)>(?P<body>.*?)</script>", re.S)
DATA = re.compile(r"""type\s*=\s*["']?application/(ld\+)?json""", re.I)


def inline_scripts():
    found = defaultdict(list)
    for page in sorted(DIST.rglob("*.html")):
        html = page.read_text(encoding="utf-8")
        for m in SCRIPT.finditer(html):
            attrs, body = m.group("attrs"), m.group("body")
            if "src=" in attrs or DATA.search(attrs) or not body.strip():
                continue
            digest = base64.b64encode(hashlib.sha256(body.encode("utf-8")).digest()).decode()
            found[f"'sha256-{digest}'"].append((page.relative_to(DIST).as_posix(), body))
    return found


def policy():
    conf = json.loads((SITE / "vercel.json").read_text(encoding="utf-8"))
    for block in conf.get("headers", []):
        for h in block.get("headers", []):
            if h.get("key", "").lower() == "content-security-policy-report-only":
                return h.get("value", "")
    return ""


def main():
    if not DIST.exists():
        sys.exit("site/dist is missing: run pnpm -C site build first")
    found = inline_scripts()
    if "--check" in sys.argv:
        value = policy()
        missing = [h for h in found if h not in value]
        for h in missing:
            print(f"site-csp: {h} (on {found[h][0][0]} and {len(found[h]) - 1} more) is not in vercel.json")
        print(f"site-csp: {len(found)} inline scripts, {len(missing)} missing from the policy")
        sys.exit(1 if missing else 0)
    for h, pages in found.items():
        first = pages[0][1].strip().splitlines()[0][:70]
        print(f"{h}  {len(pages)} pages, first {pages[0][0]}: {first}")


if __name__ == "__main__":
    main()
