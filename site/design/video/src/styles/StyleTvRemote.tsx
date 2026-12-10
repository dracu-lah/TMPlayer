import React from "react";
import { AbsoluteFill, interpolate, Sequence, useCurrentFrame, useVideoConfig } from "remotion";
import cuesJson from "./cues/02-tv-remote.json";
import { type Cues, phrases, speech, Voice } from "./kit/cues";
import { Grain, InkEndCard, LogoBug } from "./kit/Look";
import { Camera, Cap, Plate, type Track, TvClose } from "./kit/Plate";
import { duck, env, Snd } from "./kit/Sound";
import t02s1 from "./tracks/02-s1.json";
import t02s2 from "./tracks/02-s2.json";
import t02s4 from "./tracks/02-s4.json";

/*
 * Style 02 "Count the clicks": a phone filming the TV, a cut on every remote press, the counter
 * lands on the click frame. Least graded of the four. Script: scripts/styles/02-tv-remote.md.
 * The 5 presses are the ones the captures show, counted from the chat list's filter row: Down onto
 * the chat, OK, Right, OK on the video, OK on Play.
 */

const cues = cuesJson as Cues;
const FPS = 30;
const s = (sec: number) => Math.round(sec * FPS);
const FOOT = "assets/footage/02-tv-remote";
const ROUTE = `${FOOT}/clean-route.mp4`;
const SFX = "assets/sfx-styles";
const UI = "assets/sfx";

const CLICKS = [0.45, 2.55, 4.35, 5.55, 6.75];
/** Music file seconds minus video seconds: puts a bar line on the third press. */
const MUSIC_OFFSET = 9.814;
const MUSIC_END = 17.14;
const END = 16.6;
export const TV_REMOTE_FRAMES = s(END + 2);

type Shot = { at: number; to: number; body: React.ReactNode; cam?: Omit<React.ComponentProps<typeof Camera>, "children" | "durationInFrames"> };

/** Where a capture must start so its UI change at `event` lands 0.1 s after the press at `click`. */
const sync = (event: number, click: number, shotAt: number) => event - (click + 0.1 - shotAt);

const shots: Shot[] = [
  {
    // S1 macro, thumb on OK, the TV soft behind: press 1 (Down onto the chat)
    at: 0,
    to: 1.4,
    cam: { amp: 0, roll: 0, seed: 21, push: [1.05, 1.08] },
    body: (
      <Plate
        src={`${FOOT}/gen-s1-thumb.mp4`}
        from={1.55}
        track={t02s1 as Track}
        matte={`${FOOT}/matte-s1-thumb.webm`}
        look={{ blur: 4.5, brightness: 0.95 }}
        screen={<Cap src={ROUTE} from={sync(4.57, CLICKS[0], 0)} />}
      />
    ),
  },
  {
    // S2 over the shoulder, wide: press 2 (OK opens the chat)
    at: 1.4,
    to: 3.0,
    cam: { amp: 0, roll: 0, seed: 22, push: [1.04, 1.06] },
    body: (
      <Plate
        src={`${FOOT}/gen-s2-shoulder.mp4`}
        from={1.15}
        track={t02s2 as Track}
        look={{ blur: 1.1, brightness: 0.9 }}
        screen={<Cap src={ROUTE} from={sync(5.83, CLICKS[1], 1.4)} />}
      />
    ),
  },
  {
    // S3 TV close: press 3 (Right, the focus ring moves)
    at: 3.0,
    to: 4.75,
    cam: { amp: 5, roll: 0.5, seed: 23, push: [1.0, 1.02] },
    body: (
      <TvClose focus={[620, 300]} zoom={1.45} zoomEnd={1.5} turn={-5} durationInFrames={s(1.75)}>
        <Cap src={ROUTE} from={sync(7.67, CLICKS[2], 3.0)} />
      </TvClose>
    ),
  },
  {
    // S4 macro of the remote from below, TV soft: press 4 (OK on the video)
    at: 4.75,
    to: 5.95,
    cam: { amp: 0, roll: 0, seed: 24, push: [1.05, 1.07] },
    body: (
      <Plate
        src={`${FOOT}/gen-s4-remote-below.mp4`}
        from={2.5}
        track={t02s4 as Track}
        matte={`${FOOT}/matte-s4-remote-below.webm`}
        look={{ blur: 4, brightness: 0.95 }}
        screen={<Cap src={ROUTE} from={sync(9.07, CLICKS[3], 4.75)} hold={1.1} />}
      />
    ),
  },
  {
    // S5 TV close on Play: press 5
    at: 5.95,
    to: 6.85,
    cam: { amp: 5, roll: 0.45, seed: 25, push: [1.0, 1.03] },
    body: (
      <TvClose focus={[420, 520]} zoom={1.6} zoomEnd={1.66} turn={-4} durationInFrames={s(0.9)}>
        <Cap src={ROUTE} from={9.3} hold={0} />
      </TvClose>
    ),
  },
  {
    // S6 the video starts, still loading under the picture; the phone pushes in
    at: 6.85,
    to: 10.25,
    cam: { amp: 0, roll: 0, seed: 26, push: [1.45, 1.68], origin: "59% 39%" },
    body: (
      <Plate
        src={`${FOOT}/gen-s2-shoulder.mp4`}
        from={0.2}
        rate={0.9}
        track={t02s2 as Track}
        look={{ blur: 0.9, brightness: 0.95 }}
        screen={<Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={0} />}
      />
    ),
  },
  {
    // S7 thumb holding Right, the seek bar running on the TV behind
    at: 10.25,
    to: 12.9,
    cam: { amp: 0, roll: 0, seed: 27, push: [1.06, 1.1] },
    body: (
      <Plate
        src={`${FOOT}/gen-s1-thumb.mp4`}
        from={3.2}
        track={t02s1 as Track}
        matte={`${FOOT}/matte-s1-thumb.webm`}
        look={{ blur: 2.2, brightness: 1 }}
        screen={<Cap src={`${FOOT}/clean-seek.mp4`} from={2.75} />}
      />
    ),
  },
  {
    // S8 wide again: the remote goes down, the video keeps playing
    at: 12.9,
    to: END + 0.2,
    cam: { amp: 0, roll: 0, seed: 28, push: [1.04, 1.08] },
    body: (
      <Plate
        src={`${FOOT}/gen-s2-shoulder.mp4`}
        from={3.4}
        rate={0.8}
        track={t02s2 as Track}
        look={{ blur: 1, brightness: 0.95 }}
        screen={<Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={4.2} />}
      />
    ),
  },
];

const outline = (px: number) => ({ WebkitTextStroke: `${px}px #000`, paintOrder: "stroke fill" as const });

/** The counter: TikTok Sans Black, top left, pops in 3 frames exactly on the click (no spring). */
const Counter: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const n = CLICKS.filter((c) => t >= c).length;
  if (n === 0) return null;
  const last = CLICKS[n - 1];
  const k = interpolate(frame - last * fps, [0, 3], [1.28, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });
  const done = t >= 6.85;
  return (
    <div
      style={{
        position: "absolute",
        left: 70,
        top: 280,
        fontFamily: "TikTok Sans",
        fontWeight: 900,
        fontSize: done ? 150 : 260,
        lineHeight: 1,
        color: "#fff",
        scale: `${k}`,
        transformOrigin: "0 0",
        ...outline(12),
      }}
    >
      {done ? "5 clicks." : n}
    </div>
  );
};

/** Platform-style "Classic" text: TikTok Sans Bold, white, black outline, sentence case. */
const Classic: React.FC<{ text: string; y: number; size?: number }> = ({ text, y, size = 64 }) => (
  <AbsoluteFill style={{ alignItems: "center", padding: `${y}px 80px 0` }}>
    <div
      style={{
        fontFamily: "TikTok Sans",
        fontWeight: 700,
        fontSize: size,
        lineHeight: 1.15,
        color: "#fff",
        textAlign: "center",
        whiteSpace: "pre-line",
        ...outline(6),
      }}
    >
      {text}
    </div>
  </AbsoluteFill>
);

const texts = [
  { at: 0.05, to: 2.9, text: "Telegram chat to TV.\nCount the clicks.", y: 960 },
  { at: 13.35, to: END, text: "TMPlayer, free on Android TV", y: 960 },
];

/** Burned English captions, one phrase at a time, no plate, no word chip. L01 is skipped: the headline says it. */
const Captions: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const ph = phrases({ ...cues, lines: cues.lines.filter((l) => l.id !== "L01") }, 5).find((p, i, all) => t >= p.start - 0.05 && t < Math.min(p.end + 0.35, all[i + 1]?.start ?? 1e9));
  if (!ph) return null;
  return (
    <div
      style={{
        position: "absolute",
        left: 80,
        right: 80,
        top: 1330,
        textAlign: "center",
        fontFamily: "TikTok Sans",
        fontWeight: 700,
        fontSize: 52,
        lineHeight: 1.2,
        color: "#fff",
        ...outline(5),
      }}
    >
      {ph.text}
    </div>
  );
};

const Soundtrack: React.FC = () => {
  const talk = duck(speech(cues), 10);
  const bed = env([
    [1.4, -40],
    [2.6, -20],
    [6.72, -20],
    [6.75, -45],
    [7.02, -45],
    [7.05, -17],
    [MUSIC_END - 0.4, -18],
    [MUSIC_END, -40],
  ]);
  const press = (at: number, ok: boolean) => (
    <>
      <Snd src={`${UI}/${ok ? "X6-ok-click" : "X1-remote-click"}.ogg`} at={at} gain={-4} />
      <Snd src={`${SFX}/switch-click.mp3`} at={at} gain={-17} dur={0.1} />
      <Snd src={`${UI}/X19-soft-thump.ogg`} at={at + 0.01} gain={-24} />
    </>
  );
  return (
    <>
      <Voice cues={cues} gain={1} />
      <Snd src="audio/music-styles/02-tv-remote.mp3" at={1.4} from={1.4 + MUSIC_OFFSET} dur={MUSIC_END - 1.4} gain={(t) => bed(t) * talk(t)} />
      <Snd src={`${SFX}/room-tone-loop.mp3`} at={0} loop gain={-26} dur={END + 2} />
      <Snd src={`${SFX}/low-electricity-hum-fan-standin.mp3`} at={0} gain={-36} dur={END + 2} />
      {CLICKS.map((c, i) => (
        <React.Fragment key={c}>{press(c, i !== 0 && i !== 2)}</React.Fragment>
      ))}
      {/* the held Right: key repeat ticks, then a short whoosh as the picture lands */}
      {[0, 0.42, 0.8, 1.15, 1.48, 1.8, 2.1].map((d) => (
        <Snd key={d} src={`${UI}/X5-dpad-tick.ogg`} at={10.55 + d} gain={-15} />
      ))}
      <Snd src={`${SFX}/whoosh-fast.mp3`} at={12.75} onset={0.42} gain={-24} />
      <Snd src={`${SFX}/remote-drop-click.mp3`} at={14.1} onset={0.203} gain={-14} />
      <Snd src={`${UI}/X5-dpad-tick.ogg`} at={END + 0.05} gain={-16} />
    </>
  );
};

export const StyleTvRemote: React.FC = () => {
  const { fps } = useVideoConfig();
  return (
    <AbsoluteFill style={{ background: "#000" }}>
      <AbsoluteFill style={{ filter: "contrast(1.06) saturate(1.03)" }}>
        {shots.map((sh, i) => (
          <Sequence key={i} from={Math.round(sh.at * fps)} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
            <Camera {...sh.cam} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
              {sh.body}
            </Camera>
          </Sequence>
        ))}
      </AbsoluteFill>
      <Grain amount={0.08} seed={2} />
      <Sequence durationInFrames={s(10.25)}>
        <Counter />
      </Sequence>
      {texts.map((t, i) => (
        <Sequence key={i} from={Math.round(t.at * fps)} durationInFrames={Math.round((t.to - t.at) * fps)}>
          <Classic text={t.text} y={t.y} />
        </Sequence>
      ))}
      <Sequence durationInFrames={s(END)}>
        <Captions />
      </Sequence>
      <LogoBug from={6.85} until={END} />
      <Sequence from={s(END)}>
        <InkEndCard />
      </Sequence>
      <Soundtrack />
    </AbsoluteFill>
  );
};
