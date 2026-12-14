#!/usr/bin/env python3
"""Checks the site's translation catalogs against the Astro pages.

site/i18n/en.json is the source of every string the site shows; site/i18n/<tag>.json holds the
translations with the same keys and {placeholders}. After `pnpm -C site build`, which writes the
keys the pages looked up to site/.astro/used-keys.json, this fails when:

  - a key a page uses is missing from en.json (the build itself also stops on that)
  - an en.json key is used by nothing: no page, no component, no tmT() call in app.js
  - a catalog has a key English lacks, or a translation's {placeholders} differ from English
  - app.js calls tmT('key', 'English') with a key en.json lacks or with different English text

--status prints how complete each catalog is and which languages are published (>= 95 per cent).

Usage: scripts/site-i18n-check.py [--status] [--no-build-keys]
"""

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SITE = ROOT / "site"
I18N = SITE / "i18n"
APP_JS = SITE / "src" / "scripts" / "app.js"
USED = SITE / ".astro" / "used-keys.json"
PUBLISH_THRESHOLD = 0.95
LANGS = ["es-419", "pt-BR", "fr", "de", "it", "pl", "cs", "ru", "uk", "tr", "id", "vi", "ar", "fa", "zh-CN",
         "zh-TW", "ja", "ko", "hi", "bn", "ml"]
# Strings the layout keeps for languages that still carry them, though no page shows them today.
UNUSED_OK = {"build.languages"}
# The old FAQ answer that promised an Audio list (TMPlayer plays videos only since 2026-11-16). The
# catalogs still hold it; drop it from en.json and every catalog at the next sync, then this line.
UNUSED_OK |= {"ld.yes_a_chat_with_48f9"}
# The links the Home page's three setup cards carried (removed 2026-12-07 so the cards match). Keep the
# keys in en.json and the catalogs until the next sync drops them, then this line.
UNUSED_OK |= {"home.go_to_the_download_page", "home.read_the_install_steps",
             "home.sign_in_qr_alt"}
# The old FAQ answer for carrying on across devices (it named "Resume on your other devices"). The
# answer now says "Sync across my devices" under ld.yes_once_you_turn_a79b; the catalogs still hold
# the old translation under this key. Drop it from en.json and every catalog at the next sync, then
# this line.
UNUSED_OK |= {"ld.yes_once_you_turn_9ec7"}
# The old FAQ question and answer naming the VLC engine, replaced when libVLC moved off by default
# (-PtmVlc) under ld.video_stutters_try_another_aac3 and ld.try_these_in_order_a746 (2026-12-12).
# Drop them from en.json and every catalog at the next sync, then this line.
UNUSED_OK |= {"ld.video_stutters_try_another_51f8", "ld.try_these_in_order_16b3"}
# The old support popup (SupportPopup.astro, off since 2026-11-03) was replaced by the support sheet
# (components/support/, sponsor.* strings) on 2026-12-07. The catalogs still hold its four strings;
# drop them from en.json and every catalog at the next sync, then these lines.
UNUSED_OK |= {"home.bmc_pop_title", "home.bmc_pop_line", "home.bmc_pop_note", "home.bmc_pop_later"}
# The floating coffee card (CoffeeCard.astro) and the closing "Support TMPlayer" band were dropped
# for one quiet ask per page (user, 2026-12-10). The catalogs still hold their strings; drop them
# from en.json and every catalog at the next sync, then these lines.
UNUSED_OK |= {"home.bmc_card_coffee", "home.bmc_card_line", "home.bmc_card_title", "home.bmc_card_upi",
              "home.bmc_hide", "home.come_and_talk", "home.support_line", "home.support_no_ads"}
# The info button's label on the large offer (SponsorOffer), whose last user was the release page
# until it took the slim card (page review, 2026-12-10). Drop it from en.json and every catalog at
# the next sync, then this line.
UNUSED_OK |= {"home.support_why"}
# The "no iPhone app" lines, replaced when the iPhone and iPad app (apple-v releases) reached the
# site on 2026-12-07 (ld.yes_windows_10_and_3710, desktop.iphone_own_app, js.os_note_ios). The
# catalogs still hold them; drop them from en.json and every catalog at the next sync, then this line.
UNUSED_OK |= {"ld.yes_windows_10_and_cb16", "desktop.no_iphone", "js.os_note_ios_only"}
# The home page's star band, dropped when the page kept one quiet ask further down
# (2026-12-10). The catalogs still hold their strings; drop
# them from en.json and every catalog at the next sync, then these lines.
UNUSED_OK |= {"home.a_star_takes_one_click", "home.if_it_earned_its_place",
              "home.report_a_problem"}
# Support/donation UI removed from the site (LG17, 2026-12-14). The non-English catalogs still
# hold these keys until the user's next translation sync.
UNUSED_OK |= {"common.sponsor", "home.bmc_close", "home.buy_me_a_coffee", "home.github_discussions",
              "home.pay_by_upi", "home.sponsor_on_github", "home.support_tmplayer",
              "home.upi_any_amount", "home.upi_copy_id", "home.upi_id_label",
              "home.upi_open_app", "home.upi_scan", "ld.yes_it_is_free_a7e9"}
UNUSED_OK |= {f"sponsor.{k}" for k in (
    "already", "body", "coffee_alt", "continue", "decline_later", "decline_later_days",
    "decline_undo", "download_retry", "download_started", "give_again", "maybe_later",
    "medal_since", "never", "one_time", "place_card", "return_no", "return_no_note",
    "return_title", "return_yes", "skip", "slider_label", "slider_rupees", "slider_suggested",
    "slider_value", "slider_value_suggested", "slider_zero", "sponsor_amount", "sponsor_bmc",
    "sponsor_bmc_note", "sponsor_button", "thanks_done", "thanks_free", "thanks_headline",
    "thanks_note", "thanks_write", "title",
)}
# Keys of the English-only pages that read their text from en.json (the one-app comparisons under
# /alternatives/). They do not count towards a language's share, as in site/src/i18n/t.ts.
# sponsor.* (the support sheet, 2026-12-07) is English first: 38 strings at once would take every
# language under the publish line. A translated page shows them in English until the owner's next
# translation pass; drop "sponsor." here and in t.ts once the catalogs carry them.
ENGLISH_ONLY = ("vs.", "sponsor.")
PH = re.compile(r"\{(\w+)\}")
JS_RE = re.compile(r"""tmT\(\s*'([a-z0-9_]+)'\s*,\s*'((?:[^'\\]|\\.)*)'""")


def unnest(data, prefix=""):
    flat = {}
    for k, v in data.items():
        key = f"{prefix}.{k}" if prefix else k
        if isinstance(v, dict):
            flat.update(unnest(v, key))
        elif isinstance(v, str):
            flat[key] = v
    return flat


def load(tag):
    p = I18N / f"{tag}.json"
    return unnest(json.loads(p.read_text(encoding="utf-8"))) if p.exists() else {}


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--status", action="store_true")
    ap.add_argument("--no-build-keys", action="store_true", help="skip the used/unused check")
    a = ap.parse_args()
    en = load("en")
    problems = []

    if a.status:
        keys = [k for k in en if not k.startswith("build.") and not k.startswith(ENGLISH_ONLY)]
        published = ["en"]
        for tag in LANGS:
            cat = load(tag)
            share = sum(1 for k in keys if cat.get(k)) / len(keys)
            print(f"{tag}: {share:.0%} of {len(en)} strings")
            if share >= PUBLISH_THRESHOLD:
                published.append(tag)
        print("published: " + ", ".join(published))
        return 0

    js = {}
    for key, txt in JS_RE.findall(APP_JS.read_text(encoding="utf-8")):
        txt = txt.encode().decode("unicode_escape") if "\\" in txt else txt
        full = f"js.{key}"
        if full in js and js[full] != txt:
            problems.append(f"app.js: tmT('{key}') has two English texts")
        js[full] = txt
    for k, v in js.items():
        if k not in en:
            problems.append(f"app.js: tmT('{k[3:]}') has no {k} in en.json")
        elif en[k] != v:
            problems.append(f"app.js: tmT('{k[3:]}') says {v!r}, en.json says {en[k]!r}")

    if not a.no_build_keys:
        if not USED.exists():
            problems.append(f"{USED.relative_to(ROOT)} is missing: run `pnpm -C site build` first")
        else:
            used = set(json.loads(USED.read_text()))
            for k in sorted(used - set(en)):
                problems.append(f"page uses {k}, which en.json lacks")
            for k in sorted(set(en) - used - set(js) - UNUSED_OK):
                problems.append(f"en.json: {k} is used by nothing (remove it from en.json and every catalog)")

    for tag in LANGS:
        cat = load(tag)
        for k in sorted(set(cat) - set(en)):
            problems.append(f"{tag}.json: {k} is not in en.json")
        for k, v in cat.items():
            if k in en and v and sorted(PH.findall(v)) != sorted(PH.findall(en[k])):
                problems.append(f"{tag}.json: {k} has placeholders {sorted(PH.findall(v))}, "
                                f"English has {sorted(PH.findall(en[k]))} (English is shown instead)")

    for p in problems:
        print(p)
    if problems:
        print(f"site-i18n-check: {len(problems)} problems", file=sys.stderr)
        return 1
    print(f"site-i18n-check: {len(en)} strings, catalogs consistent", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
