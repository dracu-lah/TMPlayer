import React from "react";
import { AbsoluteFill, getInputProps, Img, interpolate, Sequence, spring, staticFile, useCurrentFrame } from "remotion";
import cuesJson from "./cues/06-family-ml.json";
import { type Cues, speech, Voice } from "./kit/cues";
import { type Quad, grow, matrix3d } from "./kit/homography";
import { Grain, Vignette, Wash } from "./kit/Look";
import { Camera, Clip } from "./kit/Plate";
import { db, duck, env, Snd } from "./kit/Sound";

/*
 * Style 06 "Maman's app" (Malayalam family skit, 9:16). Format read from refs/malayalam (REFS.md): held shots
 * with a slow push, a close-up on whoever speaks, a reaction shot, a deadpan hero button, then an end card.
 * Original cast (generated, public/assets/footage/06-family-ml), original voices (Gemini TTS), no film, actor or song.
 */
const cues = cuesJson as Cues;
const FPS = 30;
const s = (sec: number) => Math.round(sec * FPS);
const FOOT = "assets/footage/06-family-ml";
const SFX = "assets/sfx-styles";
const UI = "assets/sfx";
const LOGO = "assets/art/tmplayer-logo.png";
const L = Object.fromEntries(cues.lines.map((l) => [l.id, l]));
const end = (id: string) => L[id].at + L[id].dur;

/** The credits start (the "drop"): a beat after the popcorn line. */
export const DROP = 17.9;
const CREDITS_END = DROP + 5.3;
const END = CREDITS_END + 3.4;
export const FAMILY_SKIT_ML_FRAMES = s(END);
/** Music file second that lands on the drop (the track's full section starts there). */
const MUSIC_FROM = 30.859;

const ML = '"Anek Malayalam", "Anek Latin"';
const LAT = '"Anek Latin", "Anek Malayalam"';
const clamp = { extrapolateLeft: "clamp", extrapolateRight: "clamp" } as const;

/* ---------- the TV in the wide shot (corners measured on the green panel of tv-green.png, 768x1376 drawn cover at 1080 wide) ---------- */
const K = 1080 / 768;
const px = (x: number, y: number): [number, number] => [x * K, y * K - (1376 * K - 1920) / 2];
const TV_QUAD: Quad = [px(229.5, 400.5), px(538, 400.5), px(535, 582), px(233, 582)];

const TvScreen: React.FC<{ t0: number }> = ({ t0 }) => (
  <div
    style={{
      position: "absolute",
      left: 0,
      top: 0,
      width: 1920,
      height: 1080,
      transformOrigin: "0 0",
      transform: matrix3d(1920, 1080, grow(TV_QUAD, 1.01)),
      overflow: "hidden",
      background: "#06070a",
      boxShadow: "0 0 70px 24px rgba(120,160,220,0.22)",
      filter: "contrast(0.95) saturate(0.95)",
    }}
  >
    <Clip src={`assets/footage/03-family-skit/clean-family-chat.mp4`} from={t0} />
    <AbsoluteFill style={{ background: "linear-gradient(118deg, rgba(255,255,255,0.1) 0%, rgba(255,255,255,0) 55%)" }} />
  </div>
);

const WideTv: React.FC<{ dim?: number; t0?: number }> = ({ dim = 0, t0 = 1 }) => (
  <AbsoluteFill>
    <Img src={staticFile(`${FOOT}/tv-green.png`)} style={{ position: "absolute", inset: 0, width: "100%", height: "100%", objectFit: "cover" }} />
    <TvScreen t0={t0} />
    {dim > 0 ? <AbsoluteFill style={{ background: `rgba(6,7,10,${dim})` }} /> : null}
  </AbsoluteFill>
);

/* ---------- shots ---------- */
type Shot = { at: number; to: number; node: React.ReactNode; cam: Omit<React.ComponentProps<typeof Camera>, "children" | "durationInFrames"> };
const A1 = 1.9;
const A2 = L.L02.at - 0.12;
const A3 = L.L03.at - 0.1;
const A4 = end("L03") + 0.25;
const A5 = L.L04.at - 0.4;
const A6 = end("L04") + 0.55;
const shots: Shot[] = [
  // the hook: the family from behind, the TV playing their chat
  { at: 0, to: A1, cam: { amp: 2, roll: 0.15, seed: 11, push: [1.0, 1.32], origin: "50% 36%" }, node: <WideTv /> },
  { at: A1, to: A2, cam: { amp: 2, roll: 0.2, seed: 12, push: [1.0, 1.05] }, node: <Clip src={`${FOOT}/boy-talk.mp4`} from={0.4} /> },
  { at: A2, to: A3, cam: { amp: 2, roll: 0.2, seed: 13, push: [1.02, 1.07] }, node: <Clip src={`${FOOT}/girl-talk.mp4`} from={0.5} /> },
  { at: A3, to: A4, cam: { amp: 2, roll: 0.2, seed: 14, push: [1.05, 1.0] }, node: <Clip src={`${FOOT}/boy-talk.mp4`} from={1.6} /> },
  { at: A4, to: A5, cam: { amp: 3, roll: 0.3, seed: 15, push: [1.0, 1.09], origin: "62% 55%" }, node: <Clip src={`${FOOT}/family-react.mp4`} from={1.6} /> },
  { at: A5, to: A6, cam: { amp: 2, roll: 0.2, seed: 16, push: [1.0, 1.04] }, node: <Clip src={`${FOOT}/maman-enter.mp4`} from={3.4 - (L.L04.at - A5)} /> },
  { at: A6, to: DROP, cam: { amp: 3, roll: 0.3, seed: 17, push: [1.02, 1.1], origin: "75% 70%" }, node: <Clip src={`${FOOT}/family-react.mp4`} from={4.2} /> },
];

/* ---------- captions: Malayalam burned in, English gloss small under it, both clear of the Reels UI ---------- */
const split = (t: string) => t.match(/[^!?.]+[!?.]*/g)!.map((x) => x.trim()).filter(Boolean);
type Chunk = { ml: string; en: string; a: number; b: number };
const chunks: Chunk[] = cues.lines.flatMap((l) => {
  const parts = split(l.text);
  const en = split(l.gloss ?? "");
  const total = parts.reduce((n, p) => n + p.length, 0);
  let t = l.at;
  return parts.map((p, i) => {
    const d = (l.dur * p.length) / total;
    const c = { ml: p, en: en.length === parts.length ? en[i] : i === 0 ? (l.gloss ?? "") : "", a: t, b: t + d };
    t += d;
    return c;
  });
});

const COVER = Boolean((getInputProps() as { cover?: boolean }).cover);
const Captions: React.FC = () => {
  if (COVER) return null;
  const frame = useCurrentFrame();
  const t = frame / FPS;
  const c = chunks.find((k) => t >= k.a - 0.02 && t < k.b + 0.18);
  if (!c) return null;
  const f = (t - c.a) * FPS;
  const pop = interpolate(f, [0, 5], [0.9, 1], clamp);
  return (
    <AbsoluteFill style={{ justifyContent: "flex-start", alignItems: "center" }}>
      <div
        style={{
          position: "absolute",
          top: 1180,
          left: 60,
          right: 60,
          textAlign: "center",
          opacity: interpolate(f, [0, 3], [0, 1], clamp),
          transform: `scale(${pop})`,
        }}
      >
        <div
          style={{
            fontFamily: ML,
            fontWeight: 800,
            fontSize: 80,
            lineHeight: 1.28,
            color: "#fff",
            textShadow: "0 3px 0 rgba(0,0,0,0.55), 0 0 22px rgba(0,0,0,0.75), 0 0 6px rgba(0,0,0,0.9)",
          }}
        >
          {c.ml}
        </div>
        {c.en ? (
          <div
            style={{
              marginTop: 14,
              fontFamily: LAT,
              fontWeight: 600,
              fontSize: 40,
              lineHeight: 1.25,
              color: "rgba(255,255,255,0.92)",
              textShadow: "0 2px 0 rgba(0,0,0,0.5), 0 0 16px rgba(0,0,0,0.8)",
            }}
          >
            {c.en}
          </div>
        ) : null}
      </div>
    </AbsoluteFill>
  );
};

/* ---------- credits roll (over the dimmed TV wide) and the end card ---------- */
const CREDITS: [string, string, string][] = [
  ["സംവിധാനം", "Directed by", "മാമൻ (ഇപ്പോൾ പോപ്കോൺ തിരക്കിലാണ്)|Maman (currently busy with popcorn)"],
  ["തിരക്കഥ", "Written by", "നമ്മുടെ ടെലിഗ്രാം ചാറ്റുകൾ|Our Telegram chats"],
  ["അഭിനയിച്ചവർ", "Starring", "അപ്പു, മീനു, അച്ഛൻ, അമ്മ|Appu, Meenu, Achan, Amma"],
  ["പശ്ചാത്തല സംഗീതം", "Score by", "ഹാളിലെ ഫാൻ|The ceiling fan"],
  ["ടിവിയിൽ കണ്ടത്", "On the TV", "നിങ്ങളുടെ സ്വന്തം ചാറ്റിലെ വീഡിയോകൾ|Videos from your own chats"],
  ["", "", "ഒരു പോപ്കോണും പാഴായില്ല|No popcorn was wasted"],
];

const Credits: React.FC = () => {
  const frame = useCurrentFrame();
  const n = s(CREDITS_END - DROP);
  const y = interpolate(frame, [0, n], [1500, -330], clamp);
  const fade = interpolate(frame, [n - 14, n], [1, 0], clamp);
  return (
    <AbsoluteFill style={{ overflow: "hidden", opacity: fade }}>
      <AbsoluteFill style={{ background: "linear-gradient(#0d0e10 0%, rgba(13,14,16,0.0) 30%, rgba(13,14,16,0.0) 70%, #0d0e10 100%)" }} />
      <div style={{ position: "absolute", left: 70, right: 70, top: 0, transform: `translateY(${y}px)`, textAlign: "center", color: "#fff" }}>
        {CREDITS.map(([ml, en, who], i) => {
          const [wml, wen] = who.split("|");
          return (
            <div key={i} style={{ marginBottom: 78, textShadow: "0 2px 18px rgba(0,0,0,0.85)" }}>
              {ml ? (
                <div style={{ fontFamily: ML, fontSize: 40, fontWeight: 500, opacity: 0.8 }}>
                  {ml} <span style={{ fontFamily: LAT, fontSize: 30, opacity: 0.8 }}>/ {en}</span>
                </div>
              ) : null}
              <div style={{ fontFamily: ML, fontSize: 62, fontWeight: 700, lineHeight: 1.3, marginTop: 8 }}>{wml}</div>
              <div style={{ fontFamily: LAT, fontSize: 34, fontWeight: 500, opacity: 0.85 }}>{wen}</div>
            </div>
          );
        })}
      </div>
    </AbsoluteFill>
  );
};

const EndCard: React.FC = () => {
  const frame = useCurrentFrame();
  const o = interpolate(frame, [0, 5], [0, 1], clamp);
  const up = interpolate(frame, [0, 14], [26, 0], clamp);
  const drift = interpolate(frame, [0, 100], [1, 1.045], clamp);
  const pop = spring({ frame, fps: FPS, config: { damping: 11, stiffness: 120 } });
  const line = (d: number) => ({ opacity: interpolate(frame, [d, d + 8], [0, 1], clamp), transform: `translateY(${interpolate(frame, [d, d + 10], [14, 0], clamp)}px)` });
  return (
    <AbsoluteFill style={{ background: "#0D0E10", opacity: o, color: "#F2F3F5", alignItems: "center", justifyContent: "center", textAlign: "center", padding: "0 80px 120px" }}>
      <div style={{ transform: `translateY(${up}px) scale(${drift})`, display: "flex", flexDirection: "column", alignItems: "center" }}>
        <Img src={staticFile(LOGO)} style={{ width: 300, height: 300, transform: `scale(${0.82 + 0.18 * pop})` }} />
        <div style={{ marginTop: 50, fontFamily: ML, fontSize: 80, fontWeight: 800, lineHeight: 1.25, ...line(6) }}>TMPLAYER എന്ന് കമന്റ് ചെയ്യൂ</div>
        <div style={{ marginTop: 14, fontFamily: ML, fontSize: 48, fontWeight: 500, ...line(16) }}>ലിങ്ക് അയച്ചു തരാം</div>
        <div style={{ marginTop: 26, fontFamily: LAT, fontSize: 36, fontWeight: 500, ...line(24) }}>Comment TMPLAYER, we will send you the link</div>
        <div style={{ marginTop: 50, fontFamily: LAT, fontSize: 28, fontWeight: 500, ...line(32) }}>tmplayer.org/legal · Unofficial, not affiliated with Telegram</div>
      </div>
    </AbsoluteFill>
  );
};

/* ---------- sound ---------- */
const Soundtrack: React.FC = () => {
  const talk = duck(speech(cues), 7);
  return (
    <>
      <Voice cues={cues} gain={0} />
      <Snd src={`${SFX}/room-tone-loop.mp3`} at={0} loop gain={(t) => env([[0, -24], [DROP - 0.2, -24], [DROP, -60]])(t)} dur={DROP + 0.1} />
      <Snd src={`${SFX}/low-electricity-hum-fan-standin.mp3`} at={0} loop gain={-30} dur={DROP} />
      <Snd src={`${SFX}/whoosh-fast.mp3`} at={A1 - 0.1} gain={-24} dur={0.6} />
      <Snd src={`${UI}/X19-soft-thump.ogg`} at={A4 + 0.35} gain={-10} />
      <Snd src={`${UI}/X19-soft-thump.ogg`} at={A4 + 0.85} gain={-11} />
      <Snd src={`${UI}/X9-chip-pop.ogg`} at={A5 + 0.1} gain={-16} />
      <Snd src={`${UI}/X9-chip-pop.ogg`} at={A5 + 0.32} gain={-18} />
      <Snd src={`${SFX}/metal-plate-drop.mp3`} at={A5 - 0.35} gain={-20} dur={0.6} />
      <Snd src={`${UI}/X16-scratch-stop.ogg`} at={A6 - 0.05} gain={-12} />
      <Snd src={`${SFX}/whoosh-deep-impact.mp3`} at={DROP - 0.35} gain={-18} dur={1.2} />
      <Snd src={`${SFX}/short-bass-hit.mp3`} at={DROP} gain={-6} dur={1.2} />
      <Snd src={`${SFX}/boom-synth.wav`} at={DROP} gain={-9} />
      <Snd src={`${UI}/X17-success-ding.ogg`} at={CREDITS_END + 0.15} gain={-14} />
      <Snd
        src="audio/music-styles/03-family-skit.mp3"
        at={DROP}
        from={MUSIC_FROM}
        dur={END - DROP + 0.5}
        gain={(t) => env([[DROP, -17], [END - 1.2, -17], [END, -40]])(t) * db(0) * talk(t)}
      />
    </>
  );
};

const FadeIn: React.FC<{ children: React.ReactNode }> = ({ children }) => (
  <AbsoluteFill style={{ opacity: interpolate(useCurrentFrame(), [0, 6], [0, 1], clamp) }}>{children}</AbsoluteFill>
);

export const StyleFamilySkitMl: React.FC = () => (
  <AbsoluteFill style={{ background: "#000" }}>
    <AbsoluteFill style={{ filter: "brightness(1.16) saturate(1.12) contrast(1.03)" }}>
    {shots.map((sh, i) => (
      <Sequence key={i} from={s(sh.at)} durationInFrames={s(sh.to) - s(sh.at) + (i < shots.length - 1 ? 0 : 0)}>
        <Camera {...sh.cam} durationInFrames={s(sh.to) - s(sh.at)}>
          {sh.node}
        </Camera>
      </Sequence>
    ))}
    </AbsoluteFill>
    <Sequence durationInFrames={s(DROP)}>
      {/* warm grade over the live action, bottom shade for the captions */}
      <Wash color="#ff9a4a" mode="soft-light" opacity={0.16} />
      <AbsoluteFill style={{ background: "linear-gradient(transparent 52%, rgba(0,0,0,0.5) 80%)" }} />
      <Vignette strength={0.28} inner={38} />
      <Captions />
    </Sequence>
    <Sequence from={s(DROP)} durationInFrames={s(CREDITS_END - DROP)}>
      <FadeIn>
        <Camera amp={0} roll={0} seed={3} push={[1.0, 1.08]} durationInFrames={s(CREDITS_END - DROP)} origin="50% 40%">
          <WideTv dim={0.5} t0={4} />
        </Camera>
        <Credits />
      </FadeIn>
    </Sequence>
    <Sequence from={s(CREDITS_END)}>
      <EndCard />
    </Sequence>
    <Sequence durationInFrames={s(END)}>
      <Grain amount={0.14} seed={6} />
    </Sequence>
    <Soundtrack />
  </AbsoluteFill>
);

