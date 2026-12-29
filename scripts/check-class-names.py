#!/usr/bin/env python3
"""No two modules of one app may define the same class name in the same package.

Kotlin compiles each module alone, so the debug build and every test pass, and the shrunk release
build then stops in R8 (29 Dec 2026: app and ui both had a private com.tmplayer.ui.browse.Held).
Private classes count, and so does the class a file with top level functions or values becomes
(Foo.kt is FooKt, or its @file:JvmName). Run from anywhere; reads source files only.

    scripts/check-class-names.py [repository root]
    scripts/check-class-names.py --self-test
"""
import re
import sys
import tempfile
from pathlib import Path

# What each shipped app is built from: module to source set folders (None: all but the tests).
APPS = {
    "Android": {
        "app": None,
        "ui": ("commonMain", "shared", "androidMain", "synthetic"),
        "core": ("commonMain", "pureMain", "jvmSharedMain"),
    },
    "desktop": {
        "desktop": ("main",),
        "ui": ("commonMain", "shared", "jvmMain", "synthetic"),
        "core": ("commonMain", "pureMain", "jvmSharedMain"),
    },
}

SKIP = re.compile(r"""//[^\n]*|/\*|\"\"\"|"|'(?:\\.[^'\n]*|[^'\\\n])'|`[^`\n]*`""")
TOKEN = re.compile(r"::|[.:(){}\[\]]|[A-Za-z_]\w*")


def code_only(text):
    """[text] without comments and string contents; a ${...} template goes with its string."""
    out, i = [], 0
    while True:
        m = SKIP.search(text, i)
        if not m:
            out.append(text[i:])
            return "".join(out)
        out.append(text[i:m.start()])
        out.append(" ")
        found = m.group()
        if found == "/*":
            i = end_of_comment(text, m.end())
        elif found in ('"', '"""'):
            i = end_of_string(text, m.end(), found)
        else:
            i = m.end()


def end_of_comment(text, i):
    depth = 1  # Kotlin's block comments nest.
    for m in re.compile(r"/\*|\*/").finditer(text, i):
        depth += 1 if m.group() == "/*" else -1
        if not depth:
            return m.end()
    return len(text)


def end_of_string(text, i, quote):
    while i < len(text):
        if text.startswith("${", i):
            i = end_of_template(text, i + 2)
        elif quote == '"' and text[i] == "\\":
            i += 2
        elif text.startswith(quote, i):
            i += len(quote)
            while quote == '"""' and text.startswith('"', i):
                i += 1
            return i
        else:
            i += 1
    return len(text)


def end_of_template(text, i):
    depth = 1
    while i < len(text):
        m = SKIP.match(text, i)
        if m:
            found = m.group()
            if found == "/*":
                i = end_of_comment(text, m.end())
            elif found in ('"', '"""'):
                i = end_of_string(text, m.end(), found)
            else:
                i = m.end()
            continue
        depth += {"{": 1, "}": -1}.get(text[i], 0)
        i += 1
        if not depth:
            return i
    return len(text)


def classes(path, text):
    """The JVM names (package.Name) of the top level classes [path] compiles to."""
    code = code_only(text)
    package = re.search(r"^\s*package\s+([\w.]+)", code, re.M)
    prefix = package.group(1) + "." if package else ""
    names, members, depth, before, wants, after_fun = set(), False, 0, "", False, False
    for token in TOKEN.findall(code):
        name = token[0].isalpha() or token[0] == "_"
        if after_fun:
            members, after_fun = members or token != "interface", False  # fun interface is a type.
        if wants and token not in ("interface", "class"):
            if name:
                names.add(prefix + token)
            wants = False  # "object : Foo" and "object {" are anonymous.
        if token in ("(", "{", "["):
            depth += 1
        elif token in (")", "}", "]"):
            depth -= 1
        elif not depth and before not in (".", "::"):
            if token in ("class", "interface", "object"):
                wants = True
            elif token == "fun":
                after_fun = True
            elif token in ("val", "var"):
                members = True
        before = token
    if members:
        given = re.search(r'@file\s*:\s*(?:\[\s*)?(?:kotlin\.jvm\.)?JvmName\(\s*"(\w+)"', text)
        names.add(prefix + (given.group(1) if given else path.stem[:1].upper() + path.stem[1:] + "Kt"))
    return names


def sources(root, module, sets):
    base = root / module / "src"
    if not base.is_dir():
        return
    for folder in sorted(base.iterdir()):
        if sets is None and folder.name.lower().startswith(("test", "androidtest")):
            continue
        if sets is not None and folder.name not in sets:
            continue
        yield from sorted(folder.rglob("*.kt"))


def twins(root):
    """(app, class name, files) for every name two modules of one app define."""
    read = {}
    for app, modules in APPS.items():
        seen = {}
        for module, sets in modules.items():
            for path in sources(root, module, sets):
                if path not in read:
                    read[path] = classes(path, path.read_text(encoding="utf-8"))
                for name in read[path]:
                    seen.setdefault(name, {}).setdefault(module, []).append(path.relative_to(root).as_posix())
        for name, where in sorted(seen.items()):
            if len(where) > 1:
                yield app, name, [f for files in where.values() for f in files]


def self_test():
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)

        def put(file, body):
            path = root / file
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text("package a.b\n" + body, encoding="utf-8")

        put("app/src/main/java/One.kt", 'private class Held(val x: Int)\nval s = "class Ghost ${ "}" } /* "\n/* class Ghost /* nested */ */\n')
        put("ui/src/shared/kotlin/Two.kt", "class Other { class Held; fun f() {} }\nfun interface Tap { fun go() }\nclass Ghost\n")
        assert list(twins(root)) == [], list(twins(root))
        put("ui/src/shared/kotlin/Three.kt", "private class Held\n")
        assert [(a, n) for a, n, _ in twins(root)] == [("Android", "a.b.Held")], list(twins(root))
        put("app/src/main/java/Same.kt", "fun one() = 1\n")
        put("core/src/commonMain/kotlin/Same.kt", "private const val TWO = 2\n")
        assert ("Android", "a.b.SameKt") in [(a, n) for a, n, _ in twins(root)], list(twins(root))
        put("core/src/commonMain/kotlin/Same.kt", '@file:JvmName("SameCore")\nprivate const val TWO = 2\n')
        assert "a.b.SameKt" not in [n for _, n, _ in twins(root)], list(twins(root))
    print("check-class-names: self test passed")


def main():
    if sys.argv[1:] == ["--self-test"]:
        return self_test()
    root = Path(sys.argv[1]) if sys.argv[1:] else Path(__file__).resolve().parent.parent
    if not (root / "app" / "src").is_dir():
        sys.exit(f"check-class-names: no app sources under {root}")
    found = list(twins(root))
    for app, name, files in found:
        print(f"::error file={files[0]}::{name} is defined twice in the {app} app: {', '.join(files)}")
    if found:
        sys.exit(1)
    print("check-class-names: no class name is shared by two modules")


if __name__ == "__main__":
    main()
