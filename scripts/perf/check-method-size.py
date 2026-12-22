#!/usr/bin/env python3
"""check-method-size.py APK MAPPING [ALLOW]: no com.tmplayer method too large to be compiled.

ART never compiles a method over 10,000 code units (huge-method-max), so it is interpreted for
ever. The limit here is 8,000, to leave room. ALLOW (method-size-allow.txt beside this script)
names the methods that are still over it; the list may only shrink: a new method fails, and so
does a listed one that now fits.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import dexread  # noqa: E402
from dexread import BadInput  # noqa: E402

LIMIT = 8000
ALLOW = Path(__file__).resolve().parent / "method-size-allow.txt"


def oversized(apk_path, mapping_path, limit=LIMIT):
    """{original method name: code units} for com.tmplayer methods over the limit."""
    mapping = dexread.Mapping(mapping_path)
    out = {}
    for _, _, data in dexread.dex_members(apk_path):
        for method in dexread.methods(data):
            if method.units <= limit:
                continue
            name = mapping.method_name(method)
            if name.startswith("com.tmplayer."):
                out[name] = max(method.units, out.get(name, 0))
    return out


def allowed(path):
    try:
        lines = Path(path).read_text(encoding="utf-8").splitlines()
    except (OSError, UnicodeDecodeError) as e:
        raise BadInput(f"cannot read {path}: {e}") from e
    return {s for s in (line.strip() for line in lines) if s and not s.startswith("#")}


def failures(found, allow):
    out = [f"{name}: {units} code units, over {LIMIT}" for name, units in sorted(found.items()) if name not in allow]
    out += [f"{name}: fits now, take it off the list" for name in sorted(allow - set(found))]
    return out


def main(argv):
    if len(argv) not in (2, 3):
        print(__doc__.splitlines()[0], file=sys.stderr)
        return 2
    try:
        found = oversized(argv[0], argv[1])
        allow = allowed(argv[2] if len(argv) == 3 else ALLOW)
    except BadInput as e:
        print(f"check-method-size: {e}", file=sys.stderr)
        return 2
    for name, units in sorted(found.items(), key=lambda x: -x[1]):
        print(f"{units:6d} {name}" + ("  (listed)" if name in allow else ""))
    failed = failures(found, allow)
    for line in failed:
        print(f"FAIL {line}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
