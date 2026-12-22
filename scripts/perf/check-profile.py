#!/usr/bin/env python3
"""check-profile.py APK MAPPING RULES: does the packaged baseline profile cover what it should?

Decodes assets/dexopt/baseline.prof (format 010), compares its checksums with the APK's dex files
and prints the share of each package's methods that it names. Fails when a package is under its
floor. RULES (app/src/main/baseline-prof.txt) is checked for lines that match no class any more.
"""
import collections
import re
import struct
import sys
import zipfile
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import dexread  # noqa: E402
from dexread import BadInput  # noqa: E402

PROFILE = "assets/dexopt/baseline.prof"
# Package prefix and the least share of its methods the profile must name.
FLOORS = {
    "com.tmplayer.i18n": 90, "com.tmplayer.ui": 90, "com.tmplayer.data": 90, "com.tmplayer.online": 90,
    "kotlinx.coroutines.flow": 80, "androidx.datastore": 80, "kotlinx.serialization.json": 80,
}


def decode(raw):
    """{dex name: (checksum, set of method indices)}."""
    try:
        if raw[:8] != b"pro\x00010\x00":
            raise BadInput("not a version 010 profile")
        count, size, packed = struct.unpack_from("<BII", raw, 8)
        if size > dexread.MAX_BYTES or packed != len(raw) - 17:
            raise BadInput("truncated profile")
        data = zlib.decompressobj().decompress(raw[17:], size + 1)
        if len(data) != size:
            raise BadInput("truncated profile")
        o = 0
        headers = []
        for _ in range(count):
            key_size, types, hot, checksum, method_ids = struct.unpack_from("<HHIII", data, o)
            o += 16
            key = data[o:o + key_size].decode("utf-8", "replace")
            o += key_size
            headers.append((key, types, hot, checksum, method_ids))
        out = {}
        for key, types, hot, checksum, method_ids in headers:
            found = set()
            end = o + hot
            index = 0
            while o < end:
                delta, caches = struct.unpack_from("<HH", data, o)
                o += 4
                index += delta
                found.add(index)
                for _ in range(caches):
                    _, classes = struct.unpack_from("<HB", data, o)
                    o += 3
                    if classes in (6, 7):
                        continue
                    for _ in range(classes):
                        _, n = struct.unpack_from("<BB", data, o)
                        o += 2 + 2 * n
            o += 2 * types
            length = (2 * method_ids + 7) // 8
            bitmap = data[o:o + length]
            if len(bitmap) != length:
                raise BadInput("truncated profile")
            o += length
            for i, byte in enumerate(bitmap):
                while byte:
                    low = byte & -byte
                    bit = i * 8 + low.bit_length() - 1
                    if bit < 2 * method_ids:
                        found.add(bit % method_ids)
                    byte ^= low
            out[key.rsplit("!", 1)[-1].rsplit(":", 1)[-1]] = (checksum, found)
        return out
    except (struct.error, zlib.error, IndexError) as e:
        raise BadInput(f"broken profile: {e}") from e


def group_of(name):
    """The package a class counts in: one per com.tmplayer.ui subpackage, else by floor prefix."""
    package = name.rsplit(".", 1)[0]
    parts = package.split(".")
    if package.startswith("com.tmplayer"):
        return ".".join(parts[:4 if parts[2:3] == ["ui"] else 3])
    for prefix in FLOORS:
        if package == prefix or package.startswith(prefix + "."):
            return prefix
    return None


def floor_of(group):
    for prefix, floor in FLOORS.items():
        if group == prefix or group.startswith(prefix + "."):
            return floor
    return None


def shares(dexes, profile, mapping):
    """{package: (methods in the profile, methods)}."""
    total, named = collections.Counter(), collections.Counter()
    for name, crc, data in dexes:
        if name not in profile:
            checksum, indices = None, set()
        else:
            checksum, indices = profile[name]
            if checksum != crc:
                raise BadInput(f"{name}: the profile was made for another dex (crc {checksum:08x}, APK {crc:08x})")
        for method in dexread.methods(data):
            # By the method's own class, not the one R8 merged it into.
            group = group_of(mapping.method_name(method).rsplit(".", 1)[0])
            if group is None:
                continue
            total[group] += 1
            named[group] += method.index in indices
    return {g: (named[g], total[g]) for g in total}


def failures(result):
    out = []
    for prefix, floor in FLOORS.items():
        if not any(g == prefix or g.startswith(prefix + ".") for g in result):
            out.append(f"{prefix}: no method found")
    for group, (named, total) in sorted(result.items()):
        floor = floor_of(group)
        if floor is not None and 100 * named < floor * total:
            out.append(f"{group}: {100 * named // total}% under {floor}%")
    return out


def dead_rules(rules, classes):
    dead = []
    for line in rules.splitlines():
        m = re.match(r"[HSP]*L([^;]+);", line.strip())
        if not m:
            continue
        pattern = re.escape(m[1].replace("/", ".")).replace(r"\*\*", ".*").replace(r"\*", r"[^.]*")
        matcher = re.compile(pattern)
        if not any(matcher.fullmatch(c) for c in classes):
            dead.append(line.strip())
    return dead


def check(apk_path, mapping_path, rules_path):
    dexes = dexread.dex_members(apk_path)
    try:
        with zipfile.ZipFile(apk_path) as apk:
            raw = dexread.read_member(apk, PROFILE)
        rules = Path(rules_path).read_text(encoding="utf-8")
    except KeyError as e:
        raise BadInput(f"the APK has no {PROFILE}") from e
    except (OSError, UnicodeDecodeError, zipfile.BadZipFile, zlib.error) as e:
        raise BadInput(str(e)) from e
    mapping = dexread.Mapping(mapping_path)
    result = shares(dexes, decode(raw), mapping)
    return len(raw), result, dead_rules(rules, mapping.classes.values())


def main(argv):
    if len(argv) != 3:
        print(__doc__.splitlines()[0], file=sys.stderr)
        return 2
    try:
        size, result, dead = check(*argv)
    except BadInput as e:
        print(f"check-profile: {e}", file=sys.stderr)
        return 2
    for group, (named, total) in sorted(result.items()):
        floor = floor_of(group)
        print(f"{100 * named // total:4d}%  {named:5d}/{total:<5d} {group}" + (f"  (floor {floor}%)" if floor else ""))
    print(f"baseline.prof {size} bytes")
    for line in dead:
        print(f"note: no class matches {line}")
    failed = failures(result)
    for line in failed:
        print(f"FAIL {line}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
