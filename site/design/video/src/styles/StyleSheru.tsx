import React from "react";
import { AbsoluteFill, Sequence, useCurrentFrame, useVideoConfig } from "remotion";
import cuesJson from "./cues/01-sheru-boss.json";
import { type Cues, speech, Voice } from "./kit/cues";
import { Grain, InkEndCard, LogoBug, Vignette, Wash } from "./kit/Look";
import { Camera, Cap, Plate, type Track, TvClose } from "./kit/Plate";
import { duck, env, Snd } from "./kit/Sound";
import t01chair from "./tracks/01-chair.json";

/*
 * Style 01 "Lelam": Bhai, a lion-headed Kerala don (footage/01-sheru-boss/CHARACTER.md), runs an
 * auction for the right to play the chat's video on his TV; the remote is his sceptre and gavel.
 * Gold and black, slow before the drop, one-beat hits after it, hard stop on the second slam.
 * Music: Mixkit "Thunder" (drop at 20.155 s in the file).
 */

const cues = cuesJson as Cues;
const FPS = 30;
const s = (sec: number) => Math.round(sec * FPS);
const FOOT = "assets/footage/01-sheru-boss";
const SFX = "assets/sfx-styles";
const UI = "assets/sfx";

/** The drop: Bhai's OK press, the cut to the TV and the music's first downbeat. */
const DROP = 16.35;
const BEAT = 60 / 95.29;
const BAR = 4 * BEAT;
/** One bar after the drop: the second slam, the music stops dead on the downbeat. */
const STOP = DROP + BAR;
const END = 26.6;
export const SHERU_FRAMES = s(END + 2);

const GOLD = "#E3B341";

/** A box (plate px) blurred out, following the plate's source time: the wall calendar's pseudo text. */
type Box = [number, number, number, number, number];
const Redact: React.FC<{ from: number; rate?: number; keys: Box[] }> = ({ from, rate = 1, keys }) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = from + (frame / fps) * rate;
  const b = keys.length === 1 || t <= keys[0][0] ? keys[0] : t >= keys[keys.length - 1][0] ? keys[keys.length - 1] : null;
  let r = b;
  if (!r) {
    const i = keys.findIndex((k) => k[0] > t);
    const [a, c] = [keys[i - 1], keys[i]];
    const k = (t - a[0]) / (c[0] - a[0]);
    r = a.map((v, j) => v + (c[j] - v) * k) as Box;
  }
  const [, x0, y0, x1, y1] = r;
  return (
    <div
      style={{ position: "absolute", left: x0 - 10, top: y0 - 10, width: x1 - x0 + 20, height: y1 - y0 + 20, backdropFilter: "blur(14px)", borderRadius: 8 }}
    />
  );
};

type Shot = { at: number; to: number; body: React.ReactNode; cam?: Omit<React.ComponentProps<typeof Camera>, "children" | "durationInFrames"> };

const shots: Shot[] = [
  {
    // S1 hook: Bhai walks out of the smoky doorway toward the lens
    at: 0,
    to: 2.4,
    cam: { amp: 2, roll: 0.15, seed: 11, push: [1.12, 1.18], origin: "50% 40%" },
    body: (
      <>
        <Plate src={`${FOOT}/char-entry.mp4`} from={3.0} />
        <Redact from={3.0} keys={[[3.0, 254, 690, 354, 836], [5.4, 270, 706, 364, 846]]} />
      </>
    ),
  },
  {
    // S2 the remote comes down like a gavel: the auction is open
    at: 2.4,
    to: 3.35,
    cam: { amp: 1.5, roll: 0.1, seed: 2, push: [1.1, 1.13], origin: "45% 55%", jolts: [s(0.45)], joltPx: 9 },
    body: (
      <>
        <Plate src={`${FOOT}/char-gavel.mp4`} from={0.93} />
        <Redact from={0.93} keys={[[0, 924, 410, 1012, 660]]} />
      </>
    ),
  },
  {
    // S3 bid 1: the goat raises his paddle
    at: 3.35,
    to: 5.1,
    cam: { amp: 3, roll: 0.3, seed: 9, push: [1.04, 1.08] },
    body: <Plate src={`${FOOT}/char-rival.mp4`} from={0} rate={0.7} />,
  },
  {
    // S4 bid 2: a pendrive slides across the table
    at: 5.1,
    to: 6.3,
    cam: { amp: 4, roll: 0.5, seed: 4, push: [1.06, 1.09] },
    body: <Plate src={`${FOOT}/gen-s3-pendrive.mp4`} from={0.9} rate={1.2} />,
  },
  {
    // S5 Bhai over his spectacles: "Heh. Download?"
    at: 6.3,
    to: 8.6,
    cam: { amp: 1, roll: 0.1, seed: 7, push: [1.04, 1.16], origin: "50% 35%" },
    body: (
      <>
        <Plate src={`${FOOT}/char-face.mp4`} from={0.2} />
        <Redact from={0.2} keys={[[0, 206, 376, 330, 544]]} />
      </>
    ),
  },
  {
    // S6 the flick: the pendrive skids off the table
    at: 8.6,
    to: 9.3,
    cam: { amp: 1.5, roll: 0.1, seed: 3, push: [1.08, 1.1], jolts: [s(0.3)], joltPx: 3 },
    body: <Plate src={`${FOOT}/gen-s4-flick.mp4`} from={1.7} />,
  },
  {
    // S7 the goat flinches (the laugh starts over him)
    at: 9.3,
    to: 10.0,
    cam: { amp: 2, roll: 0.2, seed: 5, push: [1.08, 1.1] },
    body: <Plate src={`${FOOT}/char-rival.mp4`} from={1.15} />,
  },
  {
    // S8 the laugh: head back, spectacles slip
    at: 10.0,
    to: 12.3,
    cam: { amp: 2.5, roll: 0.3, seed: 6, push: [1.03, 1.08] },
    body: <Plate src={`${FOOT}/char-laugh.mp4`} from={0.5} />,
  },
  {
    // S9 the big chair: he points the remote, the chat list on his TV, the focus steps down
    at: 12.3,
    to: DROP,
    cam: { amp: 0, roll: 0, seed: 8, push: [1.0, 1.1], origin: "25% 47%" },
    body: (
      <Plate
        src={`${FOOT}/char-chair.mp4`}
        from={0}
        track={t01chair as Track}
        matte={`${FOOT}/matte-chair.webm`}
        look={{ blur: 0.9, brightness: 0.92, glow: "rgba(120,140,190,0.16)" }}
        screen={<Cap src={`${FOOT}/clean-chats-focus.mp4`} from={1.9} />}
      />
    ),
  },
  {
    // S10 DROP: the chat's grid opens, close on the TV
    at: DROP,
    to: DROP + BEAT,
    cam: { amp: 2, roll: 0.2, seed: 12, push: [1.0, 1.06] },
    body: (
      <TvClose focus={[960, 470]} zoom={1.02} zoomEnd={1.12} turn={-6} durationInFrames={s(BEAT)}>
        <Cap src={`${FOOT}/clean-chat-grid.mp4`} from={2.78} />
      </TvClose>
    ),
  },
  {
    // S11 the focus ring jumps one tile right
    at: DROP + BEAT,
    to: DROP + 2 * BEAT,
    cam: { amp: 3, roll: 0.3, seed: 13, push: [1.0, 1.03] },
    body: (
      <TvClose focus={[690, 520]} zoom={1.55} zoomEnd={1.62} durationInFrames={s(BEAT)}>
        <Cap src={`${FOOT}/clean-chat-grid.mp4`} from={4.35} />
      </TvClose>
    ),
  },
  {
    // S12 the video plays (picture only: the title row stays out of frame)
    at: DROP + 2 * BEAT,
    to: STOP,
    cam: { amp: 2.5, roll: 0.25, seed: 14, push: [1.0, 1.05] },
    body: (
      <TvClose focus={[980, 420]} zoom={1.3} zoomEnd={1.4} turn={6} durationInFrames={s(2 * BEAT)}>
        <Cap src={`${FOOT}/clean-playing.mp4`} from={1.2} />
      </TvClose>
    ),
  },
  {
    // S13 the second slam: sold
    at: STOP,
    to: 20.6,
    cam: { amp: 1.5, roll: 0.1, seed: 15, push: [1.12, 1.15], origin: "45% 55%", jolts: [0], joltPx: 10 },
    body: (
      <>
        <Plate src={`${FOOT}/char-gavel-alt-t2.mp4`} from={1.3} />
        <Redact from={1.3} keys={[[0, 924, 410, 1060, 660]]} />
      </>
    ),
  },
  {
    // S14 low-angle hero: the remote held like a sceptre, the ask for a comment
    at: 20.6,
    to: END + 0.2,
    cam: { amp: 1.5, roll: 0.15, seed: 16, push: [1.02, 1.05] },
    body: <Plate src={`${FOOT}/char-hero.mp4`} from={0} />,
  },
];

/** Malayalam on top (Anek Malayalam condensed, gold, black outline), small Cinzel gloss under it. */
const Line: React.FC<{ ml: string; en: string; top?: number }> = ({ ml, en, top = 1180 }) => (
  <AbsoluteFill style={{ alignItems: "center", padding: `${top}px 70px 0` }}>
    <div
      style={{
        fontFamily: "Anek Malayalam",
        fontWeight: 800,
        fontVariationSettings: '"wdth" 75',
        fontSize: 92,
        lineHeight: 1.12,
        color: GOLD,
        textAlign: "center",
        WebkitTextStroke: "3px #0b0905",
        paintOrder: "stroke fill",
        textShadow: "0 4px 18px rgba(0,0,0,0.65)",
      }}
    >
      {ml}
    </div>
    <div
      style={{
        marginTop: 16,
        fontFamily: "Cinzel",
        fontWeight: 600,
        fontSize: 36,
        letterSpacing: "0.04em",
        color: "#F1EADB",
        textAlign: "center",
        textShadow: "0 2px 10px rgba(0,0,0,0.9)",
      }}
    >
      {en}
    </div>
  </AbsoluteFill>
);

/**
 * Each spoken line cuts in on its first frame and out 0.3 s after it ends, or at the next line or the
 * drop. No springs. The gloss drops its stage notes ("(...)", "(The auction's settled.)").
 */
const texts = cues.lines
  .filter((l) => l.text)
  .map((l, i, all) => ({
    at: l.at,
    to: Math.min(l.at + l.dur + 0.3, all[i + 1]?.at ?? 1e9, l.at < DROP ? DROP : 1e9) - 0.03,
    ml: l.text,
    en: (l.gloss ?? "").replace(/\s*\([^)]*\)/g, "").trim(),
  }));

/** "TMPlayer" lands on the drop: Cinzel Bold, wide tracking, gold, one frame of flash. */
const Title: React.FC = () => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill style={{ alignItems: "center", paddingTop: 1180 }}>
      <div
        style={{
          fontFamily: "Cinzel",
          fontWeight: 700,
          fontSize: 132,
          letterSpacing: "0.08em",
          color: frame < 2 ? "#FFF3C4" : GOLD,
          WebkitTextStroke: "2px #120d04",
          paintOrder: "stroke fill",
          textShadow: "0 6px 30px rgba(0,0,0,0.7), 0 0 50px rgba(227,179,65,0.35)",
        }}
      >
        TMPlayer
      </div>
    </AbsoluteFill>
  );
};

const Grade: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <AbsoluteFill style={{ filter: "contrast(1.2) saturate(0.72) sepia(0.28) brightness(0.86)" }}>{children}</AbsoluteFill>
);

const Soundtrack: React.FC = () => {
  const talk = duck(speech(cues), 9);
  const offset = 20.155 - DROP; // file seconds minus video seconds
  const bed = env([
    [0.3, -40],
    [1.6, -14],
    [DROP - 0.1, -12],
    [DROP, -6],
  ]);
  // after "Sold": back in one bar after the stop, under the ask, out on the bar line after the card
  const tail = env([
    [STOP + BAR, -30],
    [STOP + BAR + 0.4, -15],
    [END + 1.2, -15],
    [STOP + 4 * BAR, -45],
  ]);
  const click = (at: number, g = -6) => (
    <>
      <Snd src={`${UI}/X1-remote-click.ogg`} at={at} gain={g} />
      <Snd src={`${SFX}/switch-click.mp3`} at={at} gain={g - 14} dur={0.12} />
    </>
  );
  const slam = (at: number) => (
    <>
      <Snd src={`${SFX}/wood-hard-hit-slam.mp3`} at={at} onset={0.055} gain={-4} />
      <Snd src={`${SFX}/drum-deep-impact.mp3`} at={at} onset={0.158} gain={-7} />
      <Snd src={`${SFX}/short-bass-hit.mp3`} at={at} onset={0.063} gain={-10} />
    </>
  );
  const music = "audio/music-styles/01-sheru-boss.mp3";
  return (
    <>
      <Voice cues={cues} gain={1} gains={{ L02: -1, L03: -1, LAUGH: -1 }} />
      <Snd src={music} at={0.3} from={0.3 + offset} dur={STOP - 0.3} gain={(t) => bed(t) * (t < DROP ? talk(t) : 1)} />
      <Snd src={music} at={STOP + BAR} from={STOP + BAR + offset} dur={3 * BAR} gain={(t) => tail(t) * talk(t)} />
      {/* the room and the auction crowd */}
      <Snd src={`${SFX}/room-tone-loop.mp3`} at={0} loop gain={-27} dur={END + 2} />
      <Snd src={`${SFX}/restaurant-crowd-murmur.mp3`} at={0.2} from={20} gain={env([[0.2, -60], [1.2, -33], [15.6, -33], [16.2, -60]])} dur={16} />
      <Snd src={`${SFX}/whoosh-deep-impact.mp3`} at={0.5} onset={0.273} gain={-22} />
      {slam(2.85)}
      <Snd src={`${SFX}/whoosh-air.mp3`} at={5.4} onset={0.43} rate={0.7} gain={-24} />
      <Snd src={`${SFX}/switch-click.mp3`} at={8.9} gain={-16} dur={0.15} />
      <Snd src={`${SFX}/metal-plate-drop.mp3`} at={9.15} onset={0.167} gain={-17} rate={1.25} />
      {[12.83, 13.87, 14.9, 15.97].map((a) => (
        <React.Fragment key={a}>{click(a, -12)}</React.Fragment>
      ))}
      <Snd src={`${SFX}/whoosh-fast.mp3`} at={DROP - 0.2} onset={0.42} rate={0.5} gain={-16} />
      {click(DROP - 0.03, -3)}
      <Snd src={`${SFX}/big-cinematic-impact.mp3`} at={DROP} onset={1.146} gain={-9} dur={2.5} />
      <Snd src={`${SFX}/whoosh-fast-transition.mp3`} at={DROP} onset={0.593} gain={-17} />
      {click(DROP + BEAT + 0.27, -8)}
      <Snd src={`${SFX}/crowd-cheering-victory.mp3`} at={DROP + 2 * BEAT} onset={0.549} gain={-27} dur={STOP - DROP - 2 * BEAT} />
      {slam(STOP)}
      <Snd src={`${SFX}/big-cinematic-impact.mp3`} at={STOP} onset={1.146} gain={-12} dur={3} />
      <Snd src={`${UI}/X5-dpad-tick.ogg`} at={END + 0.05} gain={-14} />
    </>
  );
};

export const StyleSheru: React.FC = () => {
  const { fps } = useVideoConfig();
  return (
    <AbsoluteFill style={{ background: "#000" }}>
      <Grade>
        {shots.map((sh, i) => (
          <Sequence key={i} from={Math.round(sh.at * fps)} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
            <Camera {...sh.cam} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
              {sh.body}
            </Camera>
          </Sequence>
        ))}
      </Grade>
      <Wash color="#D9A93B" mode="soft-light" opacity={0.4} />
      <Wash color="#0d1a12" mode="lighten" opacity={0.5} />
      <Vignette strength={0.78} inner={38} />
      <Grain amount={0.16} seed={1} />
      {texts.map((t, i) => (
        <Sequence key={i} from={Math.round(t.at * fps)} durationInFrames={Math.round((t.to - t.at) * fps)}>
          <Line ml={t.ml} en={t.en} />
        </Sequence>
      ))}
      <Sequence from={Math.round(DROP * fps)} durationInFrames={Math.round(BEAT * fps)}>
        <Title />
      </Sequence>
      <Sequence from={s(24.6)} durationInFrames={s(END - 24.6)}>
        <Line ml="പാർട്ട് 2 ഉടൻ" en="Part 2 soon" top={330} />
      </Sequence>
      <LogoBug from={DROP} until={END} />
      <Sequence from={Math.round(END * fps)}>
        <InkEndCard ml />
      </Sequence>
      <Soundtrack />
    </AbsoluteFill>
  );
};
