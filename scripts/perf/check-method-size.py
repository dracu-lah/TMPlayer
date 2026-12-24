#!/usr/bin/env python3
"""check-method-size.py APK MAPPING [ALLOW]: no com.tmplayer method too large to be compiled or run.

ART never compiles a method over 10,000 code units (huge-method-max), so it is interpreted for
ever; the limit here is 8,000, to leave room. A method past 255 registers needs the wide forms of
the instructions, and R8 once wrote code there that ART refused to load (VerifyError at start,
build 13's first APK: the root composable at 261). ALLOW (method-size-allow.txt beside this
script) names the methods still over a limit, one `name units registers` to a line: neither number
may be passed, a new method fails, and so does a listed one that now fits. Ceilings only go down.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import dexread  # noqa: E402
from dexread import BadInput  # noqa: E402

LIMIT = 8000
REGISTERS = 255
ALLOW = Path(__file__).resolve().parent / "method-size-allow.txt"


def oversized(apk_path, mapping_path):
    """{original method name: (code units, registers)} for com.tmplayer methods over a limit."""
    mapping = dexread.Mapping(mapping_path)
    out = {}
    for _, _, data in dexread.dex_members(apk_path):
        for method in dexread.methods(data):
            if method.units <= LIMIT and method.registers <= REGISTERS:
                continue
            name = mapping.method_name(method)
            if name.startswith("com.tmplayer."):
                units, registers = out.get(name, (0, 0))
                out[name] = (max(method.units, units), max(method.registers, registers))
    return out


def allowed(path):
    """{name: (most code units, most registers)}. A line that does not parse is an error."""
    try:
        lines = Path(path).read_text(encoding="utf-8").splitlines()
    except (OSError, UnicodeDecodeError) as e:
        raise BadInput(f"cannot read {path}: {e}") from e
    out = {}
    for line in (line.strip() for line in lines):
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) != 3 or not all(p.isascii() and p.isdigit() and len(p) < 9 for p in parts[1:]) or parts[0] in out:
            raise BadInput(f"bad line in {path}: {line[:120]!r}")
        out[parts[0]] = (int(parts[1]), int(parts[2]))
    return out


def failures(found, allow):
    out = []
    for name, (units, registers) in sorted(found.items()):
        if name not in allow:
            out.append(f"{name}: {units} code units and {registers} registers, over {LIMIT} or {REGISTERS}")
            continue
        most_units, most_registers = allow[name]
        if units > most_units:
            out.append(f"{name}: {units} code units, over its ceiling of {most_units}")
        if registers > most_registers:
            out.append(f"{name}: {registers} registers, over its ceiling of {most_registers}")
    out += [f"{name}: fits now, take it off the list" for name in sorted(set(allow) - set(found))]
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
    for name, (units, registers) in sorted(found.items(), key=lambda x: -x[1][0]):
        print(f"{units:6d} units {registers:4d} registers {name}" + ("  (listed)" if name in allow else ""))
    failed = failures(found, allow)
    for line in failed:
        print(f"FAIL {line}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
