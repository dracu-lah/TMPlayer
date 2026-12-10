import React from "react";
import { AbsoluteFill, Img, interpolate, Sequence, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import cuesJson from "./cues/04-founder-reply.json";
import { type Cues, phrases, speech, Voice } from "./kit/cues";
import { Grain, InkEndCard, LogoBug, Wash } from "./kit/Look";
import { Camera, Cap, Clip, Plate, type Track, TvClose } from "./kit/Plate";
import { duck, env, Snd } from "./kit/Sound";
import t04s1 from "./tracks/04-s1.json";
import t04s3 from "./tracks/04-s3.json";
import t04s9 from "./tracks/04-s9.json";
import t04s10 from "./tracks/04-s10.json";

/*
 * Style 04 "Founder replies to issue #34": night desk, cool screens, warm lamp, low contrast.
 * The real issue (requester blurred), then the real fix on the TV: sideways video, More options,
 * Rotate picture, a quarter turn. The turn is the promo build's fixture, so those shots carry a
 * small "Demo build" note. Script: scripts/styles/04-founder-reply.md.
 */

const cues = cuesJson as Cues;
const FPS = 30;
const s = (sec: number) => Math.round(sec * FPS);
const FOOT = "assets/footage/04-founder-reply";
const SFX = "assets/sfx-styles";
const UI = "assets/sfx";
const END = 42.6;
export const FOUNDER_REPLY_FRAMES = s(END + 2);

/** Music file seconds minus video seconds: a bar line on the first remote shot. */
const MUSIC_OFFSET = 11.285 - 10.85;

type Shot = { at: number; to: number; body: React.ReactNode; cam?: Omit<React.ComponentProps<typeof Camera>, "children" | "durationInFrames"> };

/**
 * The issue page in a browser, `w` wide, scrolled from `y0` to `y1` (page px) over the shot,
 * with an optional soft highlight behind a page rectangle (the quote).
 */
const Issue: React.FC<{ w: number; h: number; y0: number; y1?: number; dur: number; mark?: [number, number, number, number]; markAt?: number }> = ({
  w,
  h,
  y0,
  y1 = y0,
  dur,
  mark,
  markAt = 0,
}) => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const k = w / 1440;
  const p = Math.min(1, frame / Math.max(1, dur * fps));
  const y = y0 + (y1 - y0) * (p * p * (3 - 2 * p));
  const m = interpolate(frame, [markAt * fps, markAt * fps + 8], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });
  return (
    <AbsoluteFill style={{ background: "#fff", overflow: "hidden", width: w, height: h }}>
      <div style={{ position: "absolute", left: 0, top: -y * k, width: w, height: 2000 * k }}>
        <Img src={staticFile(`${FOOT}/issue34.png`)} style={{ width: w, height: 2000 * k }} />
        {/* the release link in the reply: no URL on screen */}
        <div style={{ position: "absolute", left: 183 * k, top: 1376 * k, width: 437 * k, height: 26 * k, backdropFilter: `blur(${5 * k}px)` }} />
        {mark ? (
          <div
            style={{
              position: "absolute",
              left: mark[0] * k,
              top: mark[1] * k,
              width: (mark[2] - mark[0]) * k * m,
              height: (mark[3] - mark[1]) * k,
              background: "rgba(255, 214, 10, 0.38)",
              mixBlendMode: "multiply",
            }}
          />
        ) : null}
      </div>
    </AbsoluteFill>
  );
};

/** The issue page drawn at 1920x1080 for TvClose (a laptop screen filmed close). */
const IssueClose: React.FC<{ y0: number; y1?: number; dur: number }> = (p) => (
  <AbsoluteFill style={{ width: 1920, height: 1080 }}>
    <Issue w={1920} h={1080} {...p} />
  </AbsoluteFill>
);

const shots: Shot[] = [
  {
    // S1 the laptop at night, issue #34 open, push in toward the quote
    at: 0,
    to: 5.75,
    cam: { amp: 0, roll: 0, seed: 51, push: [1.02, 1.08] },
    body: (
      <Plate
        src={`${FOOT}/gen-s1-laptop.mp4`}
        from={0}
        rate={1.04}
        track={t04s1 as Track}
        matte={`${FOOT}/matte-s1-laptop.webm`}
        size={[1440, 960]}
        look={{ blur: 0.6, brightness: 0.9, glow: "rgba(170,190,230,0.10)", grow: 1.004 }}
        screen={<Issue w={1440} h={960} y0={150} y1={330} dur={5.75} mark={[116, 484, 900, 512]} markAt={1.5} />}
      />
    ),
  },
  {
    // S2 phone at the TV: a phone video lying on its side
    at: 5.75,
    to: 8.2,
    cam: { amp: 4, roll: 0.4, seed: 52, push: [1.0, 1.03] },
    body: (
      <TvClose focus={[960, 540]} zoom={1.0} zoomEnd={1.05} turn={-10} tilt={3} durationInFrames={s(2.45)}>
        <Cap src={`${FOOT}/clean-real-sideways.mp4`} from={1} />
      </TvClose>
    ),
  },
  {
    // S2b the remote in hand, the sideways video on the TV behind; controls come up
    at: 8.2,
    to: 10.85,
    cam: { amp: 0, roll: 0, seed: 53, push: [1.03, 1.06] },
    body: (
      <Plate
        src={`${FOOT}/gen-s3-remote.mp4`}
        from={0.2}
        track={t04s3 as Track}
        matte={`${FOOT}/matte-s3-remote.webm`}
        look={{ blur: 1.6, brightness: 0.95 }}
        screen={<Cap src={`${FOOT}/clean-sideways-controls.mp4`} from={0.6} />}
      />
    ),
  },
  {
    // S3 TV close: focus steps right along the controls to More options
    at: 10.85,
    to: 13.5,
    cam: { amp: 4, roll: 0.4, seed: 54, push: [1.0, 1.02] },
    body: (
      <TvClose focus={[1180, 640]} zoom={1.05} zoomEnd={1.12} turn={-5} durationInFrames={s(2.65)}>
        <Cap src={`${FOOT}/clean-sideways-controls.mp4`} from={3.6} />
      </TvClose>
    ),
  },
  {
    // S4 More options: Rotate picture, Down to a quarter turn, OK: the picture turns upright live
    at: 13.5,
    to: 18.0,
    cam: { amp: 3.5, roll: 0.35, seed: 55, push: [1.0, 1.03] },
    body: (
      <TvClose focus={[960, 540]} zoom={1.0} zoomEnd={1.06} turn={-5} durationInFrames={s(4.5)}>
        <Cap src={`${FOOT}/clean-rotate-fix.mp4`} from={7.1} />
      </TvClose>
    ),
  },
  {
    // S5 the remote hand again, the upright picture playing on the TV
    at: 18.0,
    to: 23.2,
    cam: { amp: 0, roll: 0, seed: 56, push: [1.04, 1.1], origin: "40% 40%" },
    body: (
      <Plate
        src={`${FOOT}/gen-s3-remote.mp4`}
        from={0.6}
        rate={0.9}
        track={t04s3 as Track}
        matte={`${FOOT}/matte-s3-remote.webm`}
        look={{ blur: 1.3, brightness: 0.95 }}
        screen={<Cap src={`${FOOT}/clean-rotate-fix.mp4`} from={11.6} hold={4.4} />}
      />
    ),
  },
  {
    // S6 top-down at the desk, typing (kept short: the generated hands do not hold up)
    at: 23.2,
    to: 24.6,
    cam: { amp: 2, roll: 0.2, seed: 57, push: [1.08, 1.1] },
    body: <Plate src={`${FOOT}/gen-s7-typing.mp4`} from={1.0} />,
  },
  {
    // S6b the reply on the laptop, close: refused for HDR, the FFmpeg decoder and VLC
    at: 24.6,
    to: 30.55,
    cam: { amp: 3, roll: 0.3, seed: 58, push: [1.0, 1.04] },
    body: (
      <TvClose focus={[1000, 540]} zoom={1.3} zoomEnd={1.4} turn={8} tilt={4} durationInFrames={s(5.95)}>
        <IssueClose y0={1020} y1={1040} dur={5.95} />
      </TvClose>
    ),
  },
  {
    // S7 the laptop again, scrolled to Done in 1.29.0 and the closed line
    at: 30.55,
    to: 33.4,
    cam: { amp: 0, roll: 0, seed: 59, push: [1.05, 1.09] },
    body: (
      <Plate
        src={`${FOOT}/gen-s1-laptop.mp4`}
        from={3.0}
        track={t04s1 as Track}
        matte={`${FOOT}/matte-s1-laptop.webm`}
        size={[1440, 960]}
        look={{ blur: 0.6, brightness: 0.9, glow: "rgba(170,190,230,0.10)", grow: 1.004 }}
        screen={<Issue w={1440} h={960} y0={1000} y1={1080} dur={2.85} />}
      />
    ),
  },
  {
    // S7b "just me, in my free time": hands on the keys, then the desk wide
    at: 33.4,
    to: 34.8,
    cam: { amp: 2, roll: 0.2, seed: 60, push: [1.1, 1.13] },
    body: <Plate src={`${FOOT}/gen-s7-typing.mp4`} from={3.6} />,
  },
  {
    at: 34.8,
    to: 36.2,
    cam: { amp: 0, roll: 0, seed: 61, push: [1.0, 1.02] },
    body: (
      <Plate
        src={`${FOOT}/gen-s1-laptop.mp4`}
        from={0.1}
        rate={0.6}
        track={t04s1 as Track}
        matte={`${FOOT}/matte-s1-laptop.webm`}
        size={[1440, 960]}
        look={{ blur: 0.8, brightness: 0.9, glow: "rgba(170,190,230,0.12)", grow: 1.004 }}
        screen={<Issue w={1440} h={960} y0={0} dur={1.4} />}
      />
    ),
  },
  {
    // S8 over the shoulder: another video plays, the remote goes down on the sofa
    at: 36.2,
    to: 40.85,
    cam: { amp: 0, roll: 0, seed: 62, push: [1.02, 1.06] },
    body: (
      <Plate
        src={`${FOOT}/gen-s9-putdown.mp4`}
        from={0.75}
        rate={1.1}
        track={t04s9 as Track}
        matte={`${FOOT}/matte-s9-putdown.webm`}
        look={{ blur: 1.4, brightness: 0.95 }}
        screen={<Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={1.5} />}
      />
    ),
  },
  {
    // S9 a finger on the trackpad, New issue on the screen
    at: 40.85,
    to: END,
    cam: { amp: 0, roll: 0, seed: 63, push: [1.06, 1.09] },
    body: (
      <Plate
        src={`${FOOT}/gen-s10-trackpad.mp4`}
        from={2.6}
        track={t04s10 as Track}
        matte={`${FOOT}/matte-s10-trackpad.webm`}
        size={[1440, 960]}
        look={{ blur: 0.9, brightness: 0.9, glow: "rgba(170,190,230,0.08)", grow: 1.004 }}
        screen={<Issue w={1440} h={960} y0={110} dur={1.75} />}
      />
    ),
  },
];

/** Corner overlay inset during S1: the sideways TV picture the issue is about. */
const Inset: React.FC = () => (
  <div style={{ position: "absolute", right: 64, top: 340, width: 320, height: 180, borderRadius: 14, overflow: "hidden", boxShadow: "0 12px 40px rgba(0,0,0,0.6)", border: "2px solid rgba(255,255,255,0.18)" }}>
    <div style={{ width: 1920, height: 1080, scale: `${320 / 1920}`, transformOrigin: "0 0" }}>
      <Clip src={`${FOOT}/clean-real-sideways.mp4`} from={0.3} />
    </div>
  </div>
);

const Mono: React.FC<{ text: string }> = ({ text }) => (
  <div style={{ position: "absolute", left: 64, top: 280, fontFamily: "Monaspace Neon", fontSize: 28, color: "rgba(235,240,250,0.92)", textShadow: "0 2px 10px rgba(0,0,0,0.8)" }}>
    {text}
  </div>
);

/** "Demo build" in a corner for the shots of the rotation fixture. */
const Demo: React.FC = () => (
  <div style={{ position: "absolute", left: 64, top: 280, fontFamily: "Mona Sans", fontWeight: 500, fontSize: 24, color: "rgba(255,255,255,0.7)", textShadow: "0 1px 6px rgba(0,0,0,0.9)" }}>
    Demo build
  </div>
);

/** A short label above the captions, Mona Sans SemiBold on a dark plate (it often sits over the white issue page). */
const Label: React.FC<{ text: string }> = ({ text }) => {
  const frame = useCurrentFrame();
  const o = interpolate(frame, [0, 6], [0, 1], { extrapolateRight: "clamp" });
  return (
    <AbsoluteFill style={{ alignItems: "center", paddingTop: 1210, opacity: o }}>
      <div
        style={{
          margin: "0 80px",
          padding: "12px 26px 14px",
          borderRadius: 14,
          background: "rgba(10,12,16,0.74)",
          fontFamily: "Mona Sans",
          fontWeight: 650,
          fontSize: 44,
          lineHeight: 1.25,
          color: "#fff",
          textAlign: "center",
          whiteSpace: "pre-line",
        }}
      >
        {text}
      </div>
    </AbsoluteFill>
  );
};

const labels = [
  { at: 15.0, to: 18.0, text: "Rotate picture: in More options" },
  { at: 19.6, to: 23.2, text: "Your file stays as it is" },
  { at: 24.6, to: 30.55, text: "Not for HDR videos or the VLC engine" },
  { at: 30.65, to: 33.4, text: "Shipped in 1.29.0" },
  { at: 37.6, to: 40.85, text: "Open an issue on GitHub" },
];

/**
 * Phrase captions at y 1400, Mona Sans Medium. Words inside the requester's quote are shown at
 * 60 % white and go full white, underlined, as they are read.
 */
const Captions: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const all = phrases(cues, 6);
  const ph = all.find((p, i) => t >= p.start - 0.05 && t < Math.min(p.end + 0.4, all[i + 1]?.start ?? 1e9));
  if (!ph) return null;
  let inQuote = false;
  return (
    <div
      style={{
        position: "absolute",
        left: 80,
        right: 80,
        top: 1400,
        textAlign: "center",
        fontFamily: "Mona Sans",
        fontWeight: 500,
        fontSize: 50,
        lineHeight: 1.25,
        color: "#fff",
        textShadow: "0 0 3px rgba(0,0,0,0.9), 0 2px 14px rgba(0,0,0,0.85)",
      }}
    >
      {ph.words.map((w, i) => {
        if (w.text.startsWith("'")) inQuote = true;
        const quoted = inQuote;
        if (w.text.endsWith("'")) inQuote = false;
        const read = t >= w.s;
        return (
          <span
            key={i}
            style={
              quoted
                ? { color: read ? "#fff" : "rgba(255,255,255,0.6)", textDecoration: read ? "underline" : "none", textDecorationThickness: 2, textUnderlineOffset: 8 }
                : undefined
            }
          >
            {w.text}{" "}
          </span>
        );
      })}
    </div>
  );
};

const Soundtrack: React.FC = () => {
  const talk = duck(speech(cues), 9);
  const bed = env([
    [10.85, -40],
    [11.6, -19],
    [16.9, -19],
    [17.2, -15],
    [23.2, -15],
    [23.6, -21],
    [30.5, -21],
    [31, -16],
    [END - 0.3, -15],
    [END + 1.95, -45],
  ]);
  const tick = (at: number, g = -13) => <Snd src={`${UI}/X5-dpad-tick.ogg`} at={at} gain={g} />;
  const ok = (at: number) => (
    <>
      <Snd src={`${UI}/X6-ok-click.ogg`} at={at} gain={-8} />
      <Snd src={`${SFX}/switch-click.mp3`} at={at} gain={-20} dur={0.1} />
    </>
  );
  return (
    <>
      <Voice cues={cues} gain={1} />
      <Snd src="audio/music-styles/04-founder-reply.mp3" at={10.85} from={10.85 + MUSIC_OFFSET} dur={END + 2 - 10.85} gain={(t) => bed(t) * talk(t)} />
      <Snd src={`${SFX}/room-tone-cinematic.mp3`} at={0} gain={-27} dur={END + 2} />
      <Snd src={`${SFX}/refrigerator-hum-fan-standin.mp3`} at={0} gain={env([[0, -32], [5.6, -32], [5.9, -40]])} dur={6} />
      <Snd src={`${UI}/X18-soft-tap.ogg`} at={1.3} gain={-16} />
      {/* the sideways video's own sound, low */}
      <Snd src={`${SFX}/big-crowd-talking-loop.mp3`} at={5.75} from={4} gain={env([[5.75, -36], [6, -32], [10.6, -32], [10.85, -44]])} dur={5.2} />
      {ok(8.95)}
      {[11.08, 11.62, 12.15, 12.68, 13.22].map((a) => (
        <React.Fragment key={a}>{tick(a)}</React.Fragment>
      ))}
      {ok(13.95)}
      {tick(15.91)}
      {ok(17.1)}
      <Snd src={`${SFX}/whoosh-air.mp3`} at={17.4} onset={0.43} rate={1.2} gain={-22} />
      <Snd src={`${SFX}/typing-laptop-keyboard.mp3`} at={23.2} from={1} gain={-17} dur={1.4} />
      <Snd src={`${UI}/X18-soft-tap.ogg`} at={31.3} gain={-17} />
      <Snd src={`${SFX}/typing-laptop-keyboard.mp3`} at={33.4} from={4} gain={-19} dur={1.4} />
      <Snd src={`${SFX}/remote-drop-click.mp3`} at={37.55} onset={0.203} gain={-15} />
      <Snd src={`${UI}/X18-soft-tap.ogg`} at={41.6} gain={-12} />
    </>
  );
};

export const StyleFounderReply: React.FC = () => {
  const { fps } = useVideoConfig();
  return (
    <AbsoluteFill style={{ background: "#000" }}>
      <AbsoluteFill style={{ filter: "contrast(0.88) saturate(0.9) brightness(0.96)" }}>
        {shots.map((sh, i) => (
          <Sequence key={i} from={Math.round(sh.at * fps)} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
            <Camera {...sh.cam} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
              {sh.body}
            </Camera>
          </Sequence>
        ))}
      </AbsoluteFill>
      <Wash color="#0c1626" mode="lighten" opacity={0.75} />
      <Wash color="#ffb36b" mode="soft-light" opacity={0.08} />
      <Grain amount={0.1} seed={4} />
      <AbsoluteFill style={{ background: "linear-gradient(180deg, rgba(0,0,0,0) 62%, rgba(0,0,0,0.5) 72%, rgba(0,0,0,0.5) 82%, rgba(0,0,0,0) 92%)" }} />
      <Sequence durationInFrames={s(5.75)}>
        <Mono text="Reply to issue #34" />
        <Sequence from={s(1.2)}>
          <Inset />
        </Sequence>
      </Sequence>
      <Sequence from={s(13.5)} durationInFrames={s(23.2 - 13.5)}>
        <Demo />
      </Sequence>
      {labels.map((l) => (
        <Sequence key={l.text} from={s(l.at)} durationInFrames={s(l.to - l.at)}>
          <Label text={l.text} />
        </Sequence>
      ))}
      <Sequence durationInFrames={s(END)}>
        <Captions />
      </Sequence>
      <LogoBug from={8.0} until={END} />
      <Sequence from={s(END)}>
        <InkEndCard />
      </Sequence>
      <Soundtrack />
    </AbsoluteFill>
  );
};
