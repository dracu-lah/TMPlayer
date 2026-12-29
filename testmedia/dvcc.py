#!/usr/bin/env python3
"""dvcc.py IN.mp4 OUT.mp4 PROFILE COMPATIBILITY: adds a Dolby Vision configuration box to an HEVC
MP4 whose moov is last (no chunk offset moves). The picture stays plain HEVC: only the label."""
import struct
import sys

PARENTS = (b"moov", b"trak", b"mdia", b"minf", b"stbl", b"stsd", b"hvc1", b"dvh1")
# Bytes of a box's own fields before its children: stsd's count, a visual sample entry's 78.
SKIP = {b"stsd": 8, b"hvc1": 78, b"dvh1": 78}


def add(data, box):
    """data's boxes with `box` appended to the HEVC sample entry, and every parent's size grown."""
    out, pos = b"", 0
    while pos + 8 <= len(data):
        size, name = struct.unpack(">I4s", data[pos:pos + 8])
        if size < 8 or pos + size > len(data):
            break
        body = data[pos + 8:pos + size]
        if name in PARENTS:
            own = SKIP.get(name, 0)
            body = body[:own] + add(body[own:], box)
            if name in (b"hvc1", b"dvh1"):
                body += box
        out += struct.pack(">I4s", 8 + len(body), name) + body
        pos += size
    return out + data[pos:]


source, target, profile, compatibility = sys.argv[1], sys.argv[2], int(sys.argv[3]), int(sys.argv[4])
level = 1
record = bytes([1, 0, (profile << 1) | (level >> 5), ((level & 31) << 3) | 0b101, compatibility << 4]) + bytes(19)
with open(source, "rb") as f:
    data = f.read()
assert data.index(b"mdat") < data.index(b"moov"), "moov must be last"
with open(target, "wb") as f:
    f.write(add(data, struct.pack(">I4s", 32, b"dvcC") + record))
