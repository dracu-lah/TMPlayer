#!/usr/bin/env python3
"""Judges one harness run of the Windows device loss job (desktop-check.yml).

A survived loss is a pass. Every loss must be drawn again, the video reopened within 2 s of its
place, playing or paused as before, with real frames shown after it. A line that is not there fails.
The harness's lines (stdout) and the app's (stderr) can arrive out of step, so each kind is read in
its own order and matched by number.
"""
import argparse
import pathlib
import re
import sys

NEAR_MS = 2000


def judge(log, exit_code, hs_err_dirs=(), rounds=0, forced=False, paused=False):
    """(failures, losses) for the run whose output is [log]."""
    bad = []
    lines = log.splitlines()

    def found(pattern):
        return [(i, m) for i, line in enumerate(lines) if (m := re.match(pattern, line))]

    if exit_code != 0:
        bad.append(f"exit {exit_code}")
    for folder in hs_err_dirs:
        bad += [f"crash file {f.name}" for f in pathlib.Path(folder).glob("hs_err*.log")]
    if rounds and len(found(r"dev: back ")) != rounds:
        bad.append(f"{len(found(r'dev: back '))} of {rounds} rounds")

    lost = found(r"W/Window: Graphics device lost \(")
    drawn = found(r"W/Window: Drawing again with (\w+) ")
    before = found(r"dev: before position=(\d+) playing=(true|false) opened=true$")
    reopened = found(r"I/PlayerStart: open to media ready .* resume ([1-9]\d*) ms\)")
    ends = found(r"dev: end position=(\d+) playing=(true|false)$")
    losses = len(lost)

    for name, got in (("'Drawing again with'", drawn), ("place before", before), ("reopening", reopened)):
        if len(got) != losses:
            bad.append(f"{losses} losses but {len(got)} {name} lines")
    if not losses and found(r"dev: gpu (reason=|removed)"):
        bad.append("the device was lost and the app did not say so")
    if not ends:
        bad.append("no 'dev: end' line")

    if forced:
        removed = len(found(r"dev: gpu removed$"))
        # A second removal has a device to remove only when Direct3D came back.
        expected = 2 if drawn and drawn[0][1][1] == "DIRECT3D" else 1
        if removed != expected:
            bad.append(f"the device was removed {removed} times, not {expected}")
        if losses < removed or not losses:
            bad.append(f"{removed} removals but {losses} losses")

    if bad or not losses:
        return bad, losses

    for n, ((_, was), (_, back)) in enumerate(zip(before, reopened), 1):
        if abs(int(back[1]) - int(was[1])) > NEAR_MS:
            bad.append(f"loss {n}: at {was[1]} ms, reopened at {back[1]} ms")

    # The engine opened after each loss says what it showed when it is let go.
    starts = [i for i, _ in reopened] + [len(lines)]
    for n in range(losses):
        said = [m for i, m in found(r"I/MpvPlaybackEngine: Playback: .* surface=(.*?) card=.*\bshown=(\d+)")
                if starts[n] < i < starts[n + 1]]
        if not said or int(said[-1][2]) == 0:
            bad.append(f"loss {n + 1}: no frames shown after it")
        elif drawn[n][1][1].startswith("SOFTWARE") and "readback" not in said[-1][1]:
            bad.append(f"loss {n + 1}: drawn by the processor, but the surface is {said[-1][1]}")

    state = "false" if paused else "true"
    for n, (_, was) in enumerate(before, 1):
        if was[2] != state:
            bad.append(f"loss {n}: it came with playing={was[2]}, not {state}")
    place = int(reopened[-1][1][1])
    end_at, end_playing = int(ends[-1][1][1]), ends[-1][1][2]
    if not paused:
        if end_playing != "true" or end_at <= place:
            bad.append(f"the video was playing and ended at {end_at} ms, playing={end_playing}")
        return bad, losses

    # Each restart of a paused video stays where it was, until the harness presses play.
    held = found(r"dev: held position=(\d+) playing=(true|false)$")
    if len(held) != losses:
        bad.append(f"{losses} losses but {len(held)} 'dev: held' lines")
        return bad, losses
    for n, ((_, is_), (_, back)) in enumerate(zip(held, reopened), 1):
        if is_[2] != "false" or abs(int(is_[1]) - int(back[1])) > NEAR_MS:
            bad.append(f"loss {n}: the paused video did not stay paused at {back[1]} ms")
    if end_playing != "true" or end_at <= int(held[-1][1][1]):
        bad.append("the video did not play on after the pause")
    return bad, losses


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("log")
    args.add_argument("--exit", type=int, required=True)
    args.add_argument("--hs-err", nargs="*", default=[])
    args.add_argument("--rounds", type=int, default=0)
    args.add_argument("--forced", action="store_true")
    args.add_argument("--paused", action="store_true", help="the video was paused at every loss")
    a = args.parse_args()
    log = pathlib.Path(a.log).read_text(encoding="utf-8", errors="replace")
    bad, losses = judge(log, a.exit, a.hs_err, a.rounds, a.forced, a.paused)
    print(f"::notice title=Device loss::{losses} losses, exit {a.exit}")
    for line in bad:
        print(f"::error title=Device loss::{line}")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
