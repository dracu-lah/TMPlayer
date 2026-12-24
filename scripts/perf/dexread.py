"""Reads what the two compiled-code checks need: an APK's dex files and R8's mapping.txt.

Every input is untrusted: anything that does not parse raises BadInput with one line.
"""
import json
import re
import struct
import zipfile
import zlib


class BadInput(Exception):
    pass


MAX_BYTES = 200 * 1024 * 1024


def read_member(apk, name):
    info = apk.getinfo(name)
    if info.file_size > MAX_BYTES:
        raise BadInput(f"{name} is too large")
    return apk.read(info)


def dex_members(apk_path):
    """[(name, crc, bytes)] for classes.dex, classes2.dex and so on, of an APK or an app bundle."""
    try:
        with zipfile.ZipFile(apk_path) as apk:
            names = [n for n in apk.namelist() if re.fullmatch(r"(base/dex/)?classes\d*\.dex", n)]
            if not names:
                raise BadInput("the APK holds no classes.dex")
            # Named as the profile names them: without the bundle's folder.
            return [(n.rsplit("/", 1)[-1], apk.getinfo(n).CRC, read_member(apk, n)) for n in sorted(names)]
    except (OSError, zipfile.BadZipFile, zlib.error, KeyError, RuntimeError) as e:
        raise BadInput(f"cannot read the APK: {e}") from e


def _uleb(b, o):
    result = shift = 0
    while True:
        x = b[o]
        o += 1
        result |= (x & 127) << shift
        if x < 128:
            return result, o
        shift += 7
        if shift > 35:
            raise BadInput("bad uleb128")


class Method:
    __slots__ = ("index", "cls", "name", "proto", "units", "registers")

    def __init__(self, index, cls, name, proto, units, registers=0):
        self.index, self.cls, self.name, self.proto, self.units = index, cls, name, proto, units
        self.registers = registers


def methods(dex):
    """The methods that have code: (index in method_ids, class, name, proto, size in code units, registers)."""
    try:
        if dex[:4] != b"dex\n":
            raise BadInput("not a dex file")
        _, so, _, to, _, po, _, _, ms, mo, cs, co = struct.unpack_from("<12I", dex, 0x38)
        cache = {}

        def string(i):
            if i not in cache:
                (o,) = struct.unpack_from("<I", dex, so + 4 * i)
                _, o = _uleb(dex, o)
                cache[i] = dex[o:dex.index(b"\0", o)].decode("utf-8", "replace")
            return cache[i]

        def type_name(i):
            return string(struct.unpack_from("<I", dex, to + 4 * i)[0])

        def proto(i):
            _, ret, params = struct.unpack_from("<III", dex, po + 12 * i)
            args = []
            if params:
                (n,) = struct.unpack_from("<I", dex, params)
                if n > 1000:
                    raise BadInput("bad parameter list")
                args = [type_name(t) for t in struct.unpack_from(f"<{n}H", dex, params + 4)]
            return "(" + "".join(args) + ")" + type_name(ret)

        if cs * 32 > len(dex) or ms * 8 > len(dex):
            raise BadInput("bad dex header")
        out = []
        for c in range(cs):
            data = struct.unpack_from("<8I", dex, co + 32 * c)[6]
            if not data:
                continue
            o = data
            counts = []
            for _ in range(4):
                x, o = _uleb(dex, o)
                counts.append(x)
            for _ in range(counts[0] + counts[1]):
                _, o = _uleb(dex, o)
                _, o = _uleb(dex, o)
            for k in (2, 3):
                index = 0
                for _ in range(counts[k]):
                    delta, o = _uleb(dex, o)
                    _, o = _uleb(dex, o)
                    code, o = _uleb(dex, o)
                    index += delta
                    if not code:
                        continue
                    (registers,) = struct.unpack_from("<H", dex, code)
                    (units,) = struct.unpack_from("<I", dex, code + 12)
                    cls, pro, name = struct.unpack_from("<HHI", dex, mo + 8 * index)
                    out.append(Method(index, type_name(cls)[1:-1].replace("/", "."), string(name), proto(pro), units, registers))
        return out
    except (struct.error, IndexError, ValueError) as e:
        raise BadInput(f"broken dex file: {e}") from e


_PRIMITIVES = {"void": "V", "boolean": "Z", "byte": "B", "char": "C", "short": "S",
               "int": "I", "long": "J", "float": "F", "double": "D"}
_CLASS = re.compile(r"^(\S+) -> (\S+):$")
_MEMBER = re.compile(r"^ +(?:(\d+:\d+):)?(\S+) ([^\s(]+)\(([^)]*)\)((?::\d+)*) -> (\S+)$")


class Mapping:
    """R8's mapping.txt: the original names of minified classes and, on demand, of their methods."""

    def __init__(self, path):
        self.classes = {}
        frames = {}
        try:
            with open(path, encoding="utf-8", errors="replace") as f:
                current = None
                group = None
                last = None

                def close():
                    nonlocal group, last
                    if last is not None:
                        frames.setdefault(last[0], []).append(last[1:])
                    group = last = None

                for line in f:
                    line = line.rstrip("\n")
                    stripped = line.lstrip()
                    if stripped.startswith("#"):
                        if last is not None and "residualsignature" in stripped:
                            try:
                                signature = json.loads(stripped[1:])["signature"]
                                last = last[:4] + (str(signature),)
                            except (ValueError, KeyError, TypeError):
                                pass
                        continue
                    m = _CLASS.match(line)
                    if m:
                        close()
                        current = m[2]
                        self.classes[current] = m[1]
                        continue
                    m = _MEMBER.match(line)
                    if not m or current is None:
                        close()
                        continue
                    span, ret, name, params, position, short = m.groups()
                    key = (current, short, span)
                    if group != key or span is None:
                        close()
                    group = key
                    # Consecutive lines with one range are inlined frames: the last one is the
                    # method that is really there. Unless R8 added one of its own after it, at
                    # line 0 as `Holder.method` with no package: then the one before is real.
                    if last is not None and position == ":0" and name.count(".") == 1:
                        continue
                    last = ((current, short), name, ret, params, None)
                close()
        except OSError as e:
            raise BadInput(f"cannot read the mapping: {e}") from e
        if not self.classes:
            raise BadInput("the mapping names no class")
        self._frames = frames
        self._obfuscated = {orig: short for short, orig in self.classes.items()}

    def class_name(self, short):
        return self.classes.get(short, short)

    def _descriptor(self, type_name):
        dims = 0
        while type_name.endswith("[]"):
            type_name, dims = type_name[:-2], dims + 1
        base = _PRIMITIVES.get(type_name)
        if base is None:
            base = "L" + self._obfuscated.get(type_name, type_name).replace(".", "/") + ";"
        return "[" * dims + base

    def method_name(self, method):
        """`original.Class.method` for a method read from the dex."""
        candidates = []
        for name, ret, params, signature in self._frames.get((method.cls, method.name), []):
            if signature is None:
                args = "".join(self._descriptor(p) for p in params.split(",") if p)
                signature = f"({args}){self._descriptor(ret)}"
            if signature == method.proto:
                candidates.append(name)
        name = candidates[0] if candidates else method.name
        return name if "." in name else f"{self.class_name(method.cls)}.{name}"
