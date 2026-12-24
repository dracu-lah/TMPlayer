"""python3 -I scripts/perf/test_check_compiled.py : the profile and method size checks, on made-up
APKs, mappings and profiles, and on garbage."""
import importlib.util
import struct
import sys
import tempfile
import unittest
import zipfile
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import dexread  # noqa: E402


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), HERE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


profile = load("check-profile")
size = load("check-method-size")


def uleb(n):
    out = bytearray()
    while True:
        out.append((n & 127) | (128 if n > 127 else 0))
        n >>= 7
        if not n:
            return bytes(out)


def make_dex(classes, registers=None):
    """classes: {obfuscated class: [(method, code units)]}, every method ()V. Returns bytes.

    registers: {(class, method): count} for those that need more than one.
    """
    strings = sorted({"V"} | {f"L{c};" for c in classes} | {m for ms in classes.values() for m, _ in ms})
    s = {v: i for i, v in enumerate(strings)}
    types = ["V"] + [f"L{c};" for c in classes]
    methods = [(types.index(f"L{c};"), s[m], units) for c, ms in classes.items() for m, units in ms]
    needs = [(registers or {}).get((c, m), 1) for c, ms in classes.items() for m, _ in ms]
    header = 0x70
    string_ids = header
    type_ids = string_ids + 4 * len(strings)
    proto_ids = type_ids + 4 * len(types)
    method_ids = proto_ids + 12
    class_defs = method_ids + 8 * len(methods)
    data_at = class_defs + 32 * len(classes)
    data = bytearray()

    def here():
        return data_at + len(data)

    offsets = []
    for v in strings:
        offsets.append(here())
        data.extend(uleb(len(v)) + v.encode() + b"\0")
    codes = []
    for (_, _, units), count in zip(methods, needs):
        codes.append(here())
        data.extend(struct.pack("<HHHHII", count, 1, 0, 0, 0, units))
    defs = bytearray()
    index = 0
    for c, ms in classes.items():
        at = here()
        data.extend(uleb(0) + uleb(0) + uleb(len(ms)) + uleb(0))
        last = 0
        for _ in ms:
            data.extend(uleb(index - last) + uleb(1) + uleb(codes[index]))
            last = index
            index += 1
        defs.extend(struct.pack("<8I", types.index(f"L{c};"), 1, 0, 0, 0, 0, at, 0))
    out = bytearray(b"dex\n035\0".ljust(header, b"\0"))
    struct.pack_into("<12I", out, 0x38, len(strings), string_ids, len(types), type_ids, 1, proto_ids,
                     0, 0, len(methods), method_ids, len(classes), class_defs)
    out.extend(struct.pack(f"<{len(offsets)}I", *offsets))
    out.extend(struct.pack(f"<{len(types)}I", *(s[t] for t in types)))
    out.extend(struct.pack("<III", s["V"], 0, 0))
    for t, name, _ in methods:
        out.extend(struct.pack("<HHI", t, 0, name))
    out.extend(defs)
    out.extend(data)
    return bytes(out)


def make_profile(dexes, hot=(), startup=(), method_ids=64):
    """One entry per (name, crc) in dexes; `hot` and `startup` apply to the first."""
    headers, bodies = bytearray(), bytearray()
    for n, (name, crc) in enumerate(dexes):
        region = bytearray()
        last = 0
        for i in sorted(hot if n == 0 else ()):
            region.extend(struct.pack("<HH", i - last, 0))
            last = i
        bitmap = bytearray((2 * method_ids + 7) // 8)
        for i in startup if n == 0 else ():
            bitmap[i // 8] |= 1 << (i % 8)
        headers.extend(struct.pack("<HHIII", len(name), 0, len(region), crc, method_ids) + name.encode())
        bodies.extend(region + bitmap)
    data = bytes(headers + bodies)
    packed = zlib.compress(data)
    return b"pro\x00010\x00" + struct.pack("<BII", len(dexes), len(data), len(packed)) + packed


MAPPING = """com.tmplayer.i18n.Translator -> a:
    1:2:void load() -> x
    3:3:void helper():9:9 -> y
    3:3:void select():4 -> y
com.tmplayer.data.Store -> b:
    void save() -> x
kotlinx.coroutines.flow.FlowKt -> c:
    void collect() -> x
androidx.datastore.core.Store -> d:
    void read() -> x
kotlinx.serialization.json.Json -> e:
    void decode() -> x
com.tmplayer.online.Tmdb -> f:
    void find() -> x
com.tmplayer.ui.settings.SettingsScreenKt -> g:
    void SettingsScreen() -> x
"""

CLASSES = {c: [("x", 10)] for c in "abcdefg"}


class Files(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        (self.dir / "mapping.txt").write_text(MAPPING)
        (self.dir / "rules.txt").write_text("HSPLcom/tmplayer/i18n/**;->**(**)**\nLcom/tmplayer/gone/**;\n")

    def apk(self, classes=CLASSES, prof=None, registers=None, **profile_args):
        dex = make_dex(classes, registers)
        path = self.dir / "app.apk"
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("classes.dex", dex)
            if prof is None:
                prof = make_profile([("classes.dex", zlib.crc32(dex))], **profile_args)
            z.writestr("assets/dexopt/baseline.prof", prof)
        return str(path)

    def setUp_floors(self):
        for name, value in (("HOT_FLOOR", 3), ("LIBRARIES", ())):
            self.addCleanup(setattr, profile, name, getattr(profile, name))
            setattr(profile, name, value)

    def check(self, apk):
        return profile.check(apk, str(self.dir / "mapping.txt"), str(self.dir / "rules.txt"))


class ProfileTest(Files):
    def setUp(self):
        super().setUp()
        self.setUp_floors()

    def test_full_cover_passes_and_hot_and_startup_both_count(self):
        _, result, failed, _ = self.check(self.apk(hot=[0, 1, 2], startup=[3, 4, 5, 6]))
        self.assertEqual(["no class matches Lcom/tmplayer/gone/**;"], failed)
        self.assertEqual((1, 1), result["com.tmplayer.i18n"])
        self.assertEqual((1, 1), result["com.tmplayer.ui.settings"])

    def test_a_package_under_its_floor_fails(self):
        _, result, _, _ = self.check(self.apk(hot=[1, 2, 3, 4, 5, 6]))
        self.assertEqual(["com.tmplayer.i18n: 0% under 90%"], profile.failures(result))

    def test_too_few_hot_methods_fail_and_startup_ones_do_not_count(self):
        _, _, failed, hot = self.check(self.apk(hot=[0, 1], startup=[2, 3, 4, 5, 6]))
        self.assertEqual(2, hot)
        self.assertIn("2 hot methods, under 3", failed)

    def test_a_library_with_no_hot_method_fails(self):
        profile.LIBRARIES = ("kotlinx.coroutines.flow", "io.sentry.android")
        _, _, failed, _ = self.check(self.apk(hot=[0, 1, 2], startup=[3, 4, 5, 6]))
        self.assertIn("io.sentry.android: no hot method", failed)
        self.assertNotIn("kotlinx.coroutines.flow: no hot method", failed)

    def test_an_app_bundle_is_read_like_an_apk(self):
        dex = make_dex(CLASSES)
        path = self.dir / "app.aab"
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("base/dex/classes.dex", dex)
            z.writestr(profile.BUNDLE_PROFILE, make_profile([("classes.dex", zlib.crc32(dex))], hot=[0, 1, 2]))
        self.assertEqual(3, self.check(str(path))[3])

    def test_a_profile_of_another_dex_is_refused(self):
        with self.assertRaisesRegex(dexread.BadInput, "another dex"):
            self.check(self.apk(prof=make_profile([("classes.dex", 1)])))

    def test_garbage_is_refused(self):
        good = make_profile([("classes.dex", 1)])
        for bad in (b"", b"junk" * 20, good[:12], good[:-3], good[:17] + bytes(len(good) - 17),
                    b"pro\x00010\x00" + struct.pack("<BII", 1, 1 << 31, 0)):
            with self.assertRaises(dexread.BadInput):
                profile.decode(bad)
        for dex in (b"", b"junk" * 100, make_dex(CLASSES)[:200]):
            with self.assertRaises(dexread.BadInput):
                dexread.methods(dex)
        (self.dir / "not.apk").write_bytes(b"junk")
        with self.assertRaises(dexread.BadInput):
            self.check(str(self.dir / "not.apk"))
        self.assertEqual(2, profile.main([str(self.dir / "not.apk"), "x", "y"]))


class SizeTest(Files):
    def big(self):
        return self.apk(dict(CLASSES, a=[("x", 9000), ("y", 8001)], g=[("x", 8000)], c=[("x", 20000)]))

    def test_names_the_original_method_and_only_ours(self):
        found = size.oversized(self.big(), str(self.dir / "mapping.txt"))
        self.assertEqual({"com.tmplayer.i18n.Translator.load": (9000, 1),
                          "com.tmplayer.i18n.Translator.select": (8001, 1)}, found)

    def test_frames_r8_added_are_not_the_method(self):
        (self.dir / "moved.txt").write_text(
            "kotlin.jvm.internal.TypeIntrinsics -> a:\n"
            "    1:1:void com.tmplayer.ui.settings.SettingsScreenKt.SettingsScreen(int):483:483 -> x\n"
            "    1:1:void TypeIntrinsics.SettingsScreen(Composer):0 -> x\n"
            "    1:1:boolean dev.tdl.LocalFile.done():57:57 -> y\n"
            "    1:1:void run(int):0 -> y\n"
            "    1:1:void TypeIntrinsics.run(Composer):0 -> y\n")
        mapping = dexread.Mapping(str(self.dir / "moved.txt"))
        names = [mapping.method_name(dexread.Method(0, "a", n, "(I)V", 9000)) for n in ("x", "y")]
        self.assertEqual(["com.tmplayer.ui.settings.SettingsScreenKt.SettingsScreen",
                          "kotlin.jvm.internal.TypeIntrinsics.run"], names)

    def test_an_unlisted_method_over_255_registers_fails(self):
        apk = self.apk(registers={("a", "x"): 256, ("b", "x"): 255})
        found = size.oversized(apk, str(self.dir / "mapping.txt"))
        self.assertEqual({"com.tmplayer.i18n.Translator.load": (10, 256)}, found)
        self.assertEqual(1, len(size.failures(found, {})))

    def test_a_listed_method_has_a_ceiling_for_units_and_registers(self):
        allow = {"com.tmplayer.A.a": (9000, 250)}
        self.assertEqual([], size.failures({"com.tmplayer.A.a": (9000, 250)}, allow))
        self.assertEqual(["com.tmplayer.A.a: 9001 code units, over its ceiling of 9000"],
                         size.failures({"com.tmplayer.A.a": (9001, 250)}, allow))
        self.assertEqual(["com.tmplayer.A.a: 251 registers, over its ceiling of 250"],
                         size.failures({"com.tmplayer.A.a": (9000, 251)}, allow))

    def test_the_list_may_only_shrink(self):
        found = {"com.tmplayer.A.a": (9000, 20)}
        allow = {"com.tmplayer.A.a": (9000, 20)}
        self.assertEqual(1, len(size.failures(found, {})))
        self.assertEqual(["com.tmplayer.B.b: fits now, take it off the list"],
                         size.failures(found, dict(allow, **{"com.tmplayer.B.b": (9000, 20)})))

    def test_a_list_line_that_does_not_parse_is_refused(self):
        listed = self.dir / "allow.txt"
        listed.write_text("# a comment\n\ncom.tmplayer.A.a 9000 250\n")
        self.assertEqual({"com.tmplayer.A.a": (9000, 250)}, size.allowed(listed))
        for bad in ("com.tmplayer.A.a", "com.tmplayer.A.a 9000", "a b c", "a 1 -2", "a 1 2 3",
                    "a 1 " + "9" * 30, "a 1 2\na 1 2", "\x00junk"):
            listed.write_text(bad)
            with self.assertRaises(dexread.BadInput, msg=repr(bad)):
                size.allowed(listed)
        listed.write_bytes(b"\xff\xfe")
        with self.assertRaises(dexread.BadInput):
            size.allowed(listed)
        apk = self.apk()
        listed.write_text("junk")
        self.assertEqual(2, size.main([apk, str(self.dir / "mapping.txt"), str(listed)]))

    def test_the_checked_in_list_holds_no_new_name_and_no_higher_ceiling(self):
        first = {
            "com.tmplayer.MainActivityKt.Root": (13700, 250),  # split since: fits
            "com.tmplayer.data.ResumeSync.run": (14750, 360),
            "com.tmplayer.ui.downloads.DownloadsScreenKt.DownloadsScreen": (11500, 255),
            "com.tmplayer.ui.settings.SettingsScreenKt.SettingsScreen": (11334, 306),
            "com.tmplayer.ui.browse.BrowseScreenKt.BrowseScreen": (10400, 255),
            # Over 8,000 too when the gate was written, though under Android's own 10,000.
            "com.tmplayer.player.StreamWarmup.run": (8400, 255),
        }
        for name, (units, registers) in size.allowed(size.ALLOW).items():
            self.assertIn(name, first)
            self.assertLessEqual(units, first[name][0], name)
            self.assertLessEqual(registers, first[name][1], name)

    def test_garbage_mapping_is_refused(self):
        (self.dir / "bad.txt").write_bytes(b"\x00\xff\n# {nope\n")
        with self.assertRaises(dexread.BadInput):
            size.oversized(self.big(), str(self.dir / "bad.txt"))


if __name__ == "__main__":
    unittest.main()
