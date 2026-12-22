#!/usr/bin/env python3
"""Refuses a release tag without release notes.

The tag's message is the only source of the notes on the GitHub release, the Telegram post, the
site's changelog and the update popup (docs/RELEASING.md). v1.29.11 was tagged with nothing but its
own name, so all four went out empty. The pre-push hook runs this before a v* tag leaves the
machine, and release.yml runs it before anything is built.

    scripts/check-release-notes.py v1.29.12            # the annotated tag in this repository
    scripts/check-release-notes.py --file notes.txt    # the text, before tagging
"""

import argparse
import subprocess
import sys


def problems(text):
    """What is wrong with the notes in [text] (subject, blank line, one "- " line per change)."""
    lines = text.strip().splitlines()
    found = []
    if not lines or not lines[0].startswith("release: "):
        found.append('the first line must be "release: X.Y.Z"')
    if len(lines) > 1 and lines[1].strip():
        found.append("the second line must be blank")
    if not any(line.startswith("- ") and line[2:].strip() for line in lines[1:]):
        found.append('there is no "- " line saying what changed')
    if "\u2014" in text or "\u2013" in text:
        found.append("the notes hold an em or en dash")
    return found


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True, check=False).stdout


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("tag", nargs="?")
    parser.add_argument("--file", help="check this text instead of a tag")
    args = parser.parse_args()
    if bool(args.tag) == bool(args.file):
        parser.error("a tag, or --file")

    if args.file:
        name = args.file
        with open(args.file, encoding="utf-8") as f:
            found = problems(f.read())
    else:
        name = args.tag
        ref = f"refs/tags/{args.tag}"
        if git("cat-file", "-t", ref).strip() != "tag":
            found = ["it is not an annotated tag (git tag -a)"]
        else:
            found = problems(git("for-each-ref", "--format=%(contents)", ref))
    for problem in found:
        print(f"{name}: {problem}", file=sys.stderr)
    if found:
        print("Write the notes first: docs/RELEASING.md, git tag -a vX.Y.Z -F notes.txt", file=sys.stderr)
        return 1
    print(f"{name}: release notes present")
    return 0


if __name__ == "__main__":
    sys.exit(main())
