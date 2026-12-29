#!/usr/bin/env python3
"""Carries the hand-set switches of the site's latest.json into the newly written feed.

    scripts/keep-feed-switches.py site/public/latest.json "$RUNNER_TEMP/latest.json"

A release writes the feed from scratch, so without this "playListed" (the Google Play page is
live) would be switched off again by the next tag. Only a plain true is carried.
"""

import json
import sys

SWITCHES = ("playListed",)


def main(old_path, new_path):
    try:
        with open(old_path) as f:
            old = json.load(f)
    except (OSError, ValueError):
        return
    on = [key for key in SWITCHES if isinstance(old, dict) and old.get(key) is True]
    if not on:
        return
    with open(new_path) as f:
        new = json.load(f)
    new.update(dict.fromkeys(on, True))
    with open(new_path, "w") as f:
        json.dump(new, f, indent=2)
        f.write("\n")


if __name__ == "__main__":
    main(*sys.argv[1:])
