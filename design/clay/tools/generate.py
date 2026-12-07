#!/usr/bin/env python3
"""Generate the clay images from design/clay/PROMPTS.md with the Gemini API.

    GEMINI_API_KEY=... python3 -I design/clay/tools/generate.py [--model M] [--ref FILE ...] [NN ...]

Reads the art direction block (design/clay/ART-DIRECTION.md, the lines starting with "> ") and each
prompt's Subject line, sends them (plus optional style reference files) to the model, and writes
design/clay/out/<NN>-<name>.png. The key is read from the environment and never printed.
"""
import base64, json, os, re, subprocess, sys, urllib.request, urllib.error

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
MODEL = "gemini-3-pro-image"


def art_direction():
    lines = []
    for line in open(os.path.join(ROOT, "ART-DIRECTION.md"), encoding="utf-8"):
        if line.startswith("> "):
            lines.append(line[2:].strip())
    return " ".join(lines)


def prompts():
    text = open(os.path.join(ROOT, "PROMPTS.md"), encoding="utf-8").read()
    out = {}
    for m in re.finditer(r"^## (\d\d) (\S+)\n(.*?)(?=^## |\Z)", text, re.S | re.M):
        number, name, body = m.groups()
        subject = re.search(r"```\n(.*?)\n```", body, re.S)
        if subject:
            out[number] = (name, subject.group(1).strip())
    return out


def generate(model, text, refs):
    parts = [{"text": text}]
    for path in refs:
        data = base64.b64encode(open(path, "rb").read()).decode()
        parts.append({"inline_data": {"mime_type": "image/png", "data": data}})
    body = {
        "contents": [{"parts": parts}],
        "generationConfig": {"responseModalities": ["IMAGE"], "imageConfig": {"aspectRatio": "1:1"}},
    }
    request = urllib.request.Request(
        f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
        data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json", "x-goog-api-key": os.environ["GEMINI_API_KEY"]},
    )
    try:
        answer = json.load(urllib.request.urlopen(request, timeout=240))
    except urllib.error.HTTPError as error:
        return None, f"HTTP {error.code}: {error.read().decode()[:300]}"
    for candidate in answer.get("candidates", []):
        for part in candidate.get("content", {}).get("parts", []):
            inline = part.get("inlineData") or part.get("inline_data")
            if inline:
                return base64.b64decode(inline["data"]), ""
    return None, "no image in the answer: " + json.dumps(answer)[:300]


def key_out(raw, target, key):
    """Flood the key colour from the four corners, soften the edge and pull its spill out of the object."""
    last = 1023
    draw = []
    for x, y in ((6, 6), (last - 6, 6), (6, last - 6), (last - 6, last - 6)):
        draw += ["-draw", f"color {x},{y} floodfill"]
    if key == "#00FF00":
        spill = ["-channel", "G", "-fx", "min(g,max(r,b))", "+channel"]
    else:
        spill = ["-channel", "R", "-fx", "min(r,g+0.2)", "+channel", "-channel", "B", "-fx", "min(b,g+0.2)", "+channel"]
    subprocess.run(["magick", raw, "-alpha", "set", "-fuzz", "14%", "-fill", "none", *draw,
                    "-channel", "A", "-blur", "0x0.6", "-level", "30%,100%", "+channel", *spill, target], check=True)


def main(argv):
    cutout = "--cutout" in argv
    argv = [a for a in argv if a != "--cutout"]
    model, refs, wanted = MODEL, [], []
    it = iter(argv)
    for arg in it:
        if arg == "--model":
            model = next(it)
        elif arg == "--ref":
            refs.append(next(it))
        else:
            wanted.append(arg)
    direction = art_direction()
    table = prompts()
    os.makedirs(os.path.join(ROOT, "out"), exist_ok=True)
    for number in wanted or sorted(table):
        name, subject = table[number]
        lead = "Use the attached images only as a style reference (material, lighting, colour blocking, softness). Create a new, different object in that style. " if refs else ""
        if cutout:
            key = "#FF00FF" if re.search(r"green|#12A150", subject, re.I) else "#00FF00"
            subject = re.sub(r"\s*Background flat #[0-9A-Fa-f]{6}\.?", "", subject) + (
                f" OVERRIDE for this image: every pixel that is not the object is one perfectly flat chroma key colour {key}, "
                "edge to edge, no gradient, no vignette, no ground, no floor, no shadow, no reflection, no glow, and nothing "
                f"in the object uses {key} or any colour close to it.")
        image, problem = generate(model, f"Create an image. {lead}{direction} {subject}", refs)
        if image is None:
            print(number, name, "FAILED", problem)
            continue
        if cutout:
            os.makedirs(os.path.join(ROOT, "out", "cutout", "raw"), exist_ok=True)
            raw = os.path.join(ROOT, "out", "cutout", "raw", f"{number}-{name}.png")
            open(raw, "wb").write(image)
            key_out(raw, os.path.join(ROOT, "out", "cutout", f"{number}-{name}.png"), key)
            print(number, name, "cutout ok", len(image), "bytes")
            continue
        target = os.path.join(ROOT, "out", f"{number}-{name}.png")
        open(target, "wb").write(image)
        print(number, name, "ok", len(image), "bytes")


if __name__ == "__main__":
    main(sys.argv[1:])
