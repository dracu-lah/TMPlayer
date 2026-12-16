import React from "react";
import {
  AbsoluteFill,
  Loop,
  OffthreadVideo,
  Easing,
  Img,
  interpolate,
  Sequence,
  spring,
  staticFile,
  useCurrentFrame,
  useVideoConfig,
} from "remotion";
import { AnamorphicFlare } from "@/components/remocn/anamorphic-flare";
import { ImpactShake } from "@/components/remocn/impact-shake";
import cuesJson from "./cues/05-tamil-mass.json";
import { type Cues, phrases, speech, Voice } from "./kit/cues";
import { Grain, Vignette, Wash } from "./kit/Look";
import { Cap, Plate, type Track } from "./kit/Plate";
import { duck, env, Snd } from "./kit/Sound";
import t02s2 from "./tracks/02-s2.json";

/*
 * Style 05 "Mass intro" (Tamil): the TV and the remote are the hero. One slow dark push toward a TV that
 * will not play, a beat drop, the logo slams in on the kick, and the same push lands on the app running
 * on that same TV: the fix is one uninterrupted recording, zoom punches on the beats instead of cuts.
 * Format read from refs/tamil (REFS.md). Original footage, voice and music; no film, actor, line or song.
 */

const cues = cuesJson as Cues;
const FPS = 30;
const s = (sec: number) => Math.round(sec * FPS);
const FOOT = "assets/footage";
const ROUTE = `${FOOT}/02-tv-remote/clean-route.mp4`;
const PLAYING = `${FOOT}/01-sheru-boss/clean-playing.mp4`;
const PLATE = `${FOOT}/02-tv-remote/gen-s2-shoulder.mp4`;
const SFX = "assets/sfx-styles";
const UI = "assets/sfx";
const LOGO = "assets/art/tmplayer-logo.png";

/** Where the file's drop (20.155 s) lands in the video, and the music offset that puts it there. */
export const DROP = 9.0;
const MUSIC_OFFSET = 20.155 - DROP;
/** Beat times in video seconds (music file beats minus the offset), from tools/styles/beats.py. */
const FILE_BEATS = [
  20.16, 20.78, 21.41, 22.04, 22.69, 23.31, 23.94, 24.57, 25.19, 25.82, 26.47,
  27.1, 27.73, 28.35, 28.98, 29.61, 30.26, 30.88,
];
const BEATS = FILE_BEATS.map((b) => b - MUSIC_OFFSET);
/** The capture's UI events (capture seconds): Down 4.57, OK 5.83, Right 7.67, OK 9.07; it ends 9.37. Down lands on beat 3. */
const ROUTE_FROM = 4.57 - (BEATS[3] - DROP);
const ROUTE_AT = DROP;
const ROUTE_END = ROUTE_AT + (9.37 - ROUTE_FROM);
const FLAT_AT = DROP + 1.5;
const END = 21.6;
export const TAMIL_MASS_FRAMES = s(END + 4.2);

const TAMIL = '"Noto Sans Tamil", "TikTok Sans"';
const INK = "#0D0E10";
const CYAN = "#2AABEE";

const ease = {
  inOut: Easing.bezier(0.65, 0, 0.35, 1),
  expoOut: Easing.bezier(0.16, 1, 0.3, 1),
  inQuad: Easing.bezier(0.55, 0.085, 0.68, 0.53),
  backOut: Easing.bezier(0.34, 1.56, 0.64, 1),
};
const clampOpts = {
  extrapolateLeft: "clamp",
  extrapolateRight: "clamp",
} as const;

/** Value through keyframes [seconds, value, easing into this key]; each segment has its own curve. */
const keys = (t: number, pts: [number, number, ((n: number) => number)?][]) => {
  if (t <= pts[0][0]) return pts[0][1];
  for (let i = 1; i < pts.length; i++) {
    if (t <= pts[i][0]) {
      const [t0, v0] = pts[i - 1];
      const [t1, v1, e] = pts[i];
      return interpolate(t, [t0, t1], [v0, v1], {
        ...clampOpts,
        easing: e ?? ((n) => n),
      });
    }
  }
  return pts[pts.length - 1][1];
};

/** Beat punch: a 4 to 6 frame scale kick that decays on every beat from `from` to `to` (video seconds). */
const punch = (
  t: number,
  from: number,
  to: number,
  amount: number,
  every = 1,
) => {
  let k = 0;
  BEATS.forEach((b, i) => {
    if (b < from || b > to || i % every) return;
    const d = t - b;
    if (d >= 0 && d < 0.4) k = Math.max(k, amount * Math.exp(-d * 11));
  });
  return k;
};

/* ---------- what the TV shows before the drop ---------- */

const ErrorCard: React.FC = () => {
  const frame = useCurrentFrame();
  const flick = frame % 47 > 44 ? 0.55 : 1;
  return (
    <AbsoluteFill
      style={{
        background:
          "radial-gradient(ellipse at 50% 40%, #1a1d24 0%, #0a0b0e 80%)",
        alignItems: "center",
        justifyContent: "center",
        opacity: flick,
      }}
    >
      <svg
        width="260"
        height="260"
        viewBox="0 0 100 100"
        style={{ rotate: `${frame * 6}deg` }}
      >
        <circle
          cx="50"
          cy="50"
          r="40"
          fill="none"
          stroke="rgba(255,255,255,0.12)"
          strokeWidth="7"
        />
        <path
          d="M50 10 A40 40 0 0 1 90 50"
          fill="none"
          stroke="#e8eaf0"
          strokeWidth="7"
          strokeLinecap="round"
        />
      </svg>
      <div
        style={{
          marginTop: 60,
          fontFamily: "TikTok Sans",
          fontWeight: 600,
          fontSize: 70,
          color: "#e8eaf0",
        }}
      >
        Can't play this video
      </div>
      <div
        style={{
          marginTop: 16,
          fontFamily: "TikTok Sans",
          fontWeight: 400,
          fontSize: 40,
          color: "#8b909c",
        }}
      >
        Format not supported
      </div>
    </AbsoluteFill>
  );
};

/** The TV picture over time: error card, then the app recording from the drop, then the player. One screen.
 * `base` is the video second where the parent Sequence starts, so the clips are placed on the absolute timeline. */
const TvPicture: React.FC<{ base?: number }> = ({ base = 0 }) => {
  const frame = useCurrentFrame();
  const t = frame / FPS + base;
  if (t < ROUTE_AT) return <ErrorCard />;
  if (t < ROUTE_END) {
    return (
      <Sequence from={s(ROUTE_AT) - s(base)} layout="none">
        <Cap src={ROUTE} from={ROUTE_FROM} />
      </Sequence>
    );
  }
  return (
    <Sequence from={s(ROUTE_END) - s(base)} layout="none">
      <Cap src={PLAYING} from={0} />
    </Sequence>
  );
};

/* ---------- shot A: the continuous push on the plate ---------- */

const TV_CENTER = [650, 760];
const SCREEN_AT_FILL = 2.62;
/** Where the TV sits vertically from the fill on: above centre so the captions clear the Reels bottom bar. */
const TV_Y = 850;

const PushShot: React.FC = () => {
  const frame = useCurrentFrame();
  const t = frame / FPS;
  const scale = keys(t, [
    [0, 1.0],
    [3.2, 1.24, ease.inOut],
    [DROP - 2.4, 1.85, ease.inQuad],
    [DROP, 2.25, Easing.linear],
    [FLAT_AT + 0.1, SCREEN_AT_FILL, ease.expoOut],
  ]);
  const p = keys(t, [
    [0, 0],
    [DROP - 2.4, 0.5, ease.inOut],
    [FLAT_AT + 0.1, 1, ease.expoOut],
  ]);
  // camera jolt on the kick
  const d = t - DROP;
  const jx = d >= 0 && d < 0.5 ? Math.exp(-d * 9) * 26 * Math.sin(d * 70) : 0;
  const jy = d >= 0 && d < 0.5 ? Math.exp(-d * 9) * 34 * Math.cos(d * 63) : 0;
  const sway = t < DROP ? 5 * Math.sin(t * 1.1) : 0;
  const tx = (540 - TV_CENTER[0]) * p + jx + sway;
  const ty = (TV_Y - TV_CENTER[1]) * p + jy;
  const bright =
    t < DROP
      ? keys(t, [
          [0, 0.5],
          [5.5, 0.62, ease.inOut],
          [DROP, 0.78, ease.inQuad],
        ])
      : keys(t, [
          [DROP, 1.5],
          [DROP + 0.5, 1.02, ease.expoOut],
        ]);
  return (
    <AbsoluteFill style={{ background: "#050505", overflow: "hidden" }}>
      <AbsoluteFill
        style={{
          translate: `${tx}px ${ty}px`,
          scale: `${scale}`,
          transformOrigin: `${(TV_CENTER[0] / 1080) * 100}% ${(TV_CENTER[1] / 1920) * 100}%`,
          filter: `contrast(1.22) saturate(${t < DROP ? 0.8 : 1}) brightness(${bright})`,
        }}
      >
        <Plate
          src={PLATE}
          from={0.2}
          rate={0.5}
          track={t02s2 as Track}
          look={{
            blur: t < DROP ? 0.6 : 0.2,
            brightness: 1.15,
            glow: t < DROP ? "rgba(150,170,210,0.3)" : "rgba(42,171,238,0.45)",
          }}
          screen={<TvPicture />}
        />
      </AbsoluteFill>
    </AbsoluteFill>
  );
};

/* ---------- shot B: the flat TV, same picture, punches on the beats ---------- */

const Dust: React.FC = () => {
  const frame = useCurrentFrame();
  const t = frame / FPS;
  const dots = React.useMemo(
    () =>
      Array.from({ length: 34 }, (_, i) => ({
        x: (i * 197) % 1080,
        y: (i * 389) % 1920,
        r: 2 + (i % 4),
        sp: 6 + (i % 7) * 3,
        ph: i * 1.3,
      })),
    [],
  );
  const o = keys(t, [
    [0, 0],
    [1, 0.5, ease.inOut],
    [DROP - 0.2, 0.7],
    [DROP + 0.3, 0, ease.expoOut],
  ]);
  return (
    <AbsoluteFill style={{ opacity: o, mixBlendMode: "screen" }}>
      {dots.map((d, i) => (
        <div
          key={i}
          style={{
            position: "absolute",
            left: (d.x + Math.sin(t * 0.7 + d.ph) * 30 + 1080) % 1080,
            top: (d.y - t * d.sp * 3 + 3840) % 1920,
            width: d.r * 2,
            height: d.r * 2,
            borderRadius: "50%",
            background: "rgba(255,214,170,0.55)",
            filter: "blur(1px)",
          }}
        />
      ))}
    </AbsoluteFill>
  );
};

const FlatTv: React.FC<{ seqStart: number }> = ({ seqStart }) => {
  const frame = useCurrentFrame();
  const t = frame / FPS + seqStart;
  const pu = punch(t, DROP, END, 0.05, 1);
  // slow drift in, plus a bigger move toward the focus ring when the chat opens
  const z = keys(t, [
    [FLAT_AT, 1.12],
    [BEATS[8], 1.16, ease.inOut],
    [ROUTE_END, 1.2, ease.inOut],
    [END, 1.3, ease.inQuad],
  ]);
  const fx = keys(t, [
    [FLAT_AT, 0],
    [BEATS[8], -30, ease.inOut],
    [ROUTE_END, -70, ease.inOut],
    [END, 0, ease.inOut],
  ]);
  const fy = keys(t, [
    [FLAT_AT, 0],
    [ROUTE_END, -40, ease.inOut],
    [END, -10, ease.inOut],
  ]);
  const roll = 0.55 * Math.sin(t * 1.7);
  return (
    <AbsoluteFill style={{ background: "#07080b", overflow: "hidden" }}>
      <Loop durationInFrames={s(11.5)}>
        <OffthreadVideo
          src={staticFile(PLATE)}
          muted
          playbackRate={0.5}
          style={{
            position: "absolute",
            inset: 0,
            width: "100%",
            height: "100%",
            objectFit: "cover",
            filter: "blur(16px) brightness(0.42) saturate(1.25)",
            scale: "1.3",
          }}
        />
      </Loop>
      <AbsoluteFill
        style={{
          background:
            "radial-gradient(ellipse at 50% 50%, rgba(42,171,238,0.18) 0%, rgba(0,0,0,0) 62%)",
        }}
      />
      <AbsoluteFill
        style={{
          translate: `${fx}px ${fy}px`,
          scale: `${(z + pu) * 1}`,
          rotate: `${roll}deg`,
        }}
      >
        <div
          style={{
            position: "absolute",
            left: 0,
            top: TV_Y - 540 * 0.5625,
            width: 1920,
            height: 1080,
            transformOrigin: "0 0",
            scale: "0.5625",
            outline: "14px solid #0a0a0b",
            boxShadow:
              "0 0 0 16px #1b1c1f, 0 0 220px 60px rgba(42,171,238,0.3)",
            overflow: "hidden",
            filter: "contrast(1.04) saturate(1.05)",
          }}
        >
          <TvPicture base={seqStart} />
          <AbsoluteFill
            style={{
              background:
                "linear-gradient(112deg, rgba(255,255,255,0.08) 0%, rgba(255,255,255,0) 40%)",
            }}
          />
        </div>
      </AbsoluteFill>
    </AbsoluteFill>
  );
};

/* ---------- logo, captions, end card ---------- */

const outline = (px: number) => ({
  WebkitTextStroke: `${px}px #000`,
  paintOrder: "stroke fill" as const,
});

/** The persistent logo: flies from the slam position to the top of the frame and stays. */
const TopLogo: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const from = DROP + 1.35;
  if (t < from) return null;
  const k = spring({
    frame: frame - from * fps,
    fps,
    config: { damping: 15, stiffness: 120, mass: 0.9 },
  });
  const size = interpolate(k, [0, 1], [320, 230]);
  const y = interpolate(k, [0, 1], [960, 380]);
  const breathe = 1 + punch(t, FLAT_AT, END, 0.05, 2);
  const glow = k * (0.7 + punch(t, FLAT_AT, END, 1.4, 1));
  return (
    <>
      <div
        style={{
          position: "absolute",
          left: 540 - 340,
          top: y - 340,
          width: 680,
          height: 680,
          borderRadius: "50%",
          background: "radial-gradient(circle, rgba(42,171,238,0.4) 0%, rgba(42,171,238,0) 62%)",
          opacity: Math.min(1, glow),
        }}
      />
      <Img
        src={staticFile(LOGO)}
        style={{
          position: "absolute",
          left: 540 - size / 2,
          top: y - size / 2,
          width: size,
          height: size,
          scale: `${breathe}`,
          filter: "drop-shadow(0 12px 30px rgba(0,0,0,0.6))",
        }}
      />
    </>
  );
};

const Captions: React.FC = () => {
  const frame = useCurrentFrame();
  const t = frame / FPS;
  const ps = phrases(cues, 4);
  const ph = ps.find(
    (p, i) =>
      t >= p.start - 0.04 && t < Math.min(p.end + 0.3, ps[i + 1]?.start ?? 1e9),
  );
  if (!ph) return null;
  const line = cues.lines.find(
    (l) => ph.start >= l.at - 0.01 && ph.start < l.at + l.dur,
  );
  const shout = line?.role === "shout";
  const a = t - ph.start;
  const pop = interpolate(a, [0, 0.12], [shout ? 1.5 : 1.2, 1], {
    ...clampOpts,
    easing: ease.backOut,
  });
  const o =
    interpolate(a, [-0.04, 0.05], [0, 1], clampOpts) *
    interpolate(t, [ph.end + 0.12, ph.end + 0.3], [1, 0], clampOpts);
  const first =
    ps.indexOf(ph) === ps.findIndex((p) => line && p.start >= line.at - 0.01);
  return (
    <AbsoluteFill
      style={{ alignItems: "center", paddingTop: 1270, opacity: o }}
    >
      <div
        style={{
          fontFamily: TAMIL,
          fontWeight: 800,
          fontSize: shout ? 112 : 84,
          lineHeight: 1.25,
          color: shout ? CYAN : "#fff",
          textAlign: "center",
          scale: `${pop}`,
          padding: "0 70px",
          ...outline(shout ? 12 : 10),
        }}
      >
        {ph.text}
      </div>
      {line?.gloss && line.gloss !== line.text ? (
        <div
          style={{
            marginTop: 14,
            fontFamily: "TikTok Sans",
            fontWeight: 600,
            fontSize: 40,
            color: "#fff",
            opacity: first || true ? 0.92 : 0,
            textAlign: "center",
            padding: "0 90px",
            ...outline(5),
          }}
        >
          {line.gloss}
        </div>
      ) : null}
    </AbsoluteFill>
  );
};

const Flash: React.FC = () => {
  const frame = useCurrentFrame();
  const f = frame - s(DROP);
  const o = f >= 0 && f < 6 ? [1, 0.85, 0.55, 0.3, 0.15, 0.05][f] : 0;
  // second, softer one as the video starts playing
  const g = frame - s(ROUTE_END);
  const o2 = g >= 0 && g < 4 ? [0.45, 0.25, 0.12, 0.05][g] : 0;
  return (
    <AbsoluteFill
      style={{
        background: "#fff",
        opacity: Math.max(o, o2),
        mixBlendMode: "screen",
      }}
    />
  );
};

const EndCard: React.FC = () => {
  const frame = useCurrentFrame();
  const t = frame / FPS;
  const o = interpolate(t, [0.9, 1.35], [0, 1], { ...clampOpts, easing: ease.expoOut });
  const y = interpolate(t, [0.9, 1.35], [40, 0], { ...clampOpts, easing: ease.expoOut });
  return (
    <AbsoluteFill style={{ background: INK }}>
      <AnamorphicFlare tint={CYAN} backgroundColor={INK} y={0.3}>
        <Img src={staticFile(LOGO)} style={{ width: 300, height: 300, translate: "0 -330px" }} />
      </AnamorphicFlare>
      <AbsoluteFill style={{ scale: `${1 + t * 0.012}`, alignItems: "center", paddingTop: 800, opacity: o, translate: `0 ${y}px`, textAlign: "center" }}>
        <div style={{ fontFamily: '"TikTok Sans"', fontWeight: 900, fontSize: 124, lineHeight: 1.1, color: CYAN }}>TMPLAYER</div>
        <div style={{ marginTop: 10, fontFamily: TAMIL, fontWeight: 800, fontSize: 84, lineHeight: 1.3, color: "#F2F3F5" }}>னு கமெண்ட் பண்ணு</div>
        <div style={{ marginTop: 34, fontFamily: "TikTok Sans", fontWeight: 600, fontSize: 52, color: "#F2F3F5", opacity: 0.9 }}>Comment TMPLAYER</div>
        <div style={{ marginTop: 10, fontFamily: "TikTok Sans", fontWeight: 400, fontSize: 38, color: "#F2F3F5", opacity: 0.7 }}>We'll send you the link</div>
        <div style={{ marginTop: 60, fontFamily: "TikTok Sans", fontWeight: 400, fontSize: 28, color: "#F2F3F5", opacity: 0.5 }}>Unofficial, not affiliated with Telegram.</div>
      </AbsoluteFill>
    </AbsoluteFill>
  );
};

/* ---------- sound ---------- */

const Soundtrack: React.FC = () => {
  const talk = duck(speech(cues), 7);
  const bed = env([
    [0, -30],
    [3, -18],
    [DROP - 0.25, -16],
    [DROP - 0.2, -50],
    [DROP + 0.005, -9],
    [END - 1.2, -11],
    [END + 1.6, -40],
  ]);
  const press = (at: number, ok: boolean) => (
    <>
      <Snd
        src={`${UI}/${ok ? "X6-ok-click" : "X5-dpad-tick"}.ogg`}
        at={at}
        gain={ok ? -5 : -9}
      />
      <Snd src={`${SFX}/switch-click.mp3`} at={at} gain={-17} dur={0.1} />
    </>
  );
  const ev = (c: number) => ROUTE_AT + (c - ROUTE_FROM);
  return (
    <>
      <Voice cues={cues} gain={0} />
      <Snd
        src="audio/music-styles/01-sheru-boss.mp3"
        at={0}
        from={MUSIC_OFFSET}
        dur={END + 1.8}
        gain={(t) => bed(t) * talk(t)}
      />
      <Snd
        src={`${SFX}/room-tone-cinematic.mp3`}
        at={0}
        gain={(t) =>
          env([
            [0, -26],
            [DROP - 0.3, -26],
            [DROP, -60],
          ])(t)
        }
        dur={DROP + 0.1}
      />
      <Snd src={`${SFX}/riser-synth.wav`} at={DROP - 6} gain={-15} />
      <Snd src={`${SFX}/boom-synth.wav`} at={DROP} gain={-3} />
      <Snd src={`${SFX}/short-bass-hit.mp3`} at={DROP} gain={-8} dur={1.2} />
      <Snd
        src={`${SFX}/crowd-cheering-victory.mp3`}
        at={DROP + 0.05}
        gain={-17}
        dur={4}
      />
      <Snd src={`${SFX}/whistle-synth.wav`} at={DROP + 0.2} gain={-13} />
      <Snd
        src={`${SFX}/whoosh-deep-impact.mp3`}
        at={DROP - 0.3}
        gain={-20}
        dur={1.2}
      />
      {press(ev(4.57), false)}
      {press(ev(5.83), true)}
      {press(ev(7.67), false)}
      {press(ev(9.07), true)}
      <Snd
        src={`${SFX}/whoosh-fast-transition.mp3`}
        at={ROUTE_END - 0.15}
        gain={-20}
        dur={1.0}
      />
      <Snd src={`${SFX}/whistle-synth.wav`} at={ROUTE_END} gain={-18} />
      <Snd src={`${SFX}/whoosh-air.mp3`} at={END - 0.1} gain={-18} dur={1.2} />
      <Snd
        src={`${SFX}/short-bass-hit.mp3`}
        at={END + 0.9}
        gain={-14}
        dur={0.8}
      />
    </>
  );
};

/* ---------- the composition ---------- */

export const StyleTamilMass: React.FC = () => {
  return (
    <AbsoluteFill style={{ background: "#000" }}>
      <Sequence durationInFrames={s(FLAT_AT) + 5}>
        <PushShot />
      </Sequence>
      <Sequence from={s(FLAT_AT)} durationInFrames={s(END - FLAT_AT)}>
        <FadeIn frames={4}>
          <FlatTv seqStart={FLAT_AT} />
        </FadeIn>
      </Sequence>
      <Sequence durationInFrames={s(DROP)}>
        <Wash color="#ff8a3c" mode="soft-light" opacity={0.28} />
        <Wash color="#0b3a4a" mode="lighten" opacity={0.18} />
      </Sequence>
      {/* grade, over both shots */}
      <Sequence durationInFrames={s(END)}>
        <Dust />
        <Vignette strength={0.62} inner={30} />
        <Grain amount={0.2} seed={5} />
      </Sequence>
      <Sequence from={s(DROP) - 7} durationInFrames={s(1.45)}>
        <ImpactShake
          backgroundColor="transparent"
          intensity={1.3}
          colors={{ background: "transparent" }}
        >
          <Img src={staticFile(LOGO)} style={{ width: 320, height: 320 }} />
        </ImpactShake>
      </Sequence>
      <Sequence durationInFrames={s(END)}>
        <TopLogo />
        <Captions />
        <Flash />
      </Sequence>
      <Sequence from={s(END)}>
        <EndCard />
      </Sequence>
      <Soundtrack />
    </AbsoluteFill>
  );
};

const FadeIn: React.FC<{ frames: number; children: React.ReactNode }> = ({
  frames,
  children,
}) => {
  const frame = useCurrentFrame();
  return (
    <AbsoluteFill
      style={{ opacity: interpolate(frame, [0, frames], [0, 1], clampOpts) }}
    >
      {children}
    </AbsoluteFill>
  );
};
