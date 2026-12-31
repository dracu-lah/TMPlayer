#!/usr/bin/env python3
"""Prints one value of a .properties file as Gradle (java.util.Properties) reads it.

    scripts/read-property.py <file> <key>

For scripts/recompress-apk.sh, which signs with the same keystore.properties the build signed
with: spaces around the separator and backslash escapes must mean what they meant to the build.
Nothing is printed for a key the file does not have.
"""

import re
import sys

SPACE = " \t\f"


def unescape(text):
    def one(m):
        if m.group(1):
            return chr(int(m.group(1), 16))
        return {"t": "\t", "n": "\n", "r": "\r", "f": "\f"}.get(m.group(2), m.group(2))

    return re.sub(r"\\(?:u([0-9a-fA-F]{4})|(.))", one, text, flags=re.S)


def parse(text):
    values = {}
    lines = iter(re.split(r"\r\n|\r|\n", text))
    for line in lines:
        line = line.lstrip(SPACE)
        if not line or line[0] in "#!":
            continue
        # An odd number of closing backslashes carries the line on.
        while (len(line) - len(line.rstrip("\\"))) % 2:
            line = line[:-1] + next(lines, "").lstrip(SPACE)
        key = re.match(r"(?:\\.|[^\\=: \t\f])*", line).group(0)
        rest = line[len(key):].lstrip(SPACE)
        if rest[:1] in ("=", ":"):
            rest = rest[1:].lstrip(SPACE)
        values[unescape(key)] = unescape(rest)
    return values


if __name__ == "__main__":
    # Properties.load(InputStream) reads ISO 8859-1.
    with open(sys.argv[1], encoding="latin-1", newline="") as f:
        sys.stdout.reconfigure(encoding="utf-8")
        sys.stdout.write(parse(f.read()).get(sys.argv[2], ""))
