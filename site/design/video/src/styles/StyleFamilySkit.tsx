import React from "react";
import { AbsoluteFill, Sequence, useCurrentFrame, useVideoConfig } from "remotion";
import cuesJson from "./cues/03-family-skit.json";
import { type Cues, speech, Voice } from "./kit/cues";
import { Grain, InkEndCard, LogoBug, Wash } from "./kit/Look";
import { Camera, Cap, Plate, type Track, TvClose } from "./kit/Plate";
import { duck, env, Snd } from "./kit/Sound";
import { PhonePov, Screen } from "./PhoneChat";
import t03phone from "./tracks/03-s3-phone.json";
import t03s7 from "./tracks/03-s7.json";
import t03s11 from "./tracks/03-s11.json";

/*
 * Style 03 "Amma takes the remote": a family skit, warm daylight, lifted blacks, POV from the sofa.
 * Malayalam dialogue with Malayalam subtitles and a small English line. The video on the TV is the
 * promo build's demo content (a sunset), not a real wedding. Script: scripts/styles/03-family-skit.md.
 */

const cues = cuesJson as Cues;
const FPS = 30;
const s = (sec: number) => Math.round(sec * FPS);
const FOOT = "assets/footage/03-family-skit";
const SFX = "assets/sfx-styles";
const UI = "assets/sfx";

/** Music file seconds minus video seconds: the track's full section starts on a bar at the catch. */
const MUSIC_OFFSET = 30.859 - 15.9;
const MUSIC_IN = 15.9;
const MUSIC_STOP = 43.93 - MUSIC_OFFSET;
const END = 33.0;
export const FAMILY_SKIT_FRAMES = s(END + 2);

type Shot = { at: number; to: number; body: React.ReactNode; cam?: Omit<React.ComponentProps<typeof Camera>, "children" | "durationInFrames"> };

const phoneLook = { blur: 0.5, brightness: 0.92, glow: "rgba(0,0,0,0)", grow: 1 };

const shots: Shot[] = [
  {
    // S1 POV: your phone in your hand, the family group open, a video at the bottom
    at: 0,
    to: 2.4,
    cam: { amp: 0, roll: 0, seed: 31, push: [1.18, 1.22], origin: "52% 62%" },
    body: (
      <Plate
        src={`${FOOT}/gen-s3-tiltup.mp4`}
        from={0.5}
        rate={0.36}
        track={t03phone as Track}
        matte={`${FOOT}/matte-s3-phone.webm`}
        size={[620, 1290]}
        look={phoneLook}
        screen={<Screen />}
      />
    ),
  },
  {
    // S2 insert: the thumb taps the video, it plays tiny on the phone
    at: 2.4,
    to: 5.75,
    cam: { amp: 5, roll: 0.5, seed: 32, push: [1.0, 1.04] },
    body: <PhonePov tapAt={0.5} playing={0.6} durationInFrames={s(3.35)} />,
  },
  {
    // S3 POV tilts up from the phone to the big TV, dark, across the room
    at: 5.75,
    to: 8.7,
    cam: { amp: 2, roll: 0.25, seed: 33, push: [1.03, 1.05] },
    body: <Plate src={`${FOOT}/gen-s3-tiltup.mp4`} from={1.45} rate={0.68} />,
  },
  {
    // S4 back to the phone, unsure (the long laptop-and-HDMI line)
    at: 8.7,
    to: 12.3,
    cam: { amp: 5, roll: 0.5, seed: 34, push: [1.0, 1.07] },
    body: <PhonePov lean={18} durationInFrames={s(3.6)} />,
  },
  {
    // S5 a hand with bangles enters from the left, palm up, waits
    at: 12.3,
    to: 14.25,
    cam: { amp: 2, roll: 0.2, seed: 35, push: [1.06, 1.09] },
    body: <Plate src={`${FOOT}/gen-s5-palm.mp4`} from={0.75} />,
  },
  {
    // S6 macro: the remote goes into the palm, the fingers close; music in on the catch
    at: 14.25,
    to: MUSIC_IN,
    cam: { amp: 1.5, roll: 0.15, seed: 36, push: [1.1, 1.13], origin: "50% 70%" },
    body: <Plate src={`${FOOT}/gen-s6-remote-palm.mp4`} from={1.15} rate={1.3} />,
  },
  {
    // S7 over Amma's shoulder: Home, focus down to the family chat, OK into its grid
    at: MUSIC_IN,
    to: 18.0,
    cam: { amp: 0, roll: 0, seed: 37, push: [1.03, 1.07], origin: "50% 35%" },
    body: (
      <Plate
        src={`${FOOT}/gen-s7-shoulder.mp4`}
        from={1.0}
        rate={1.3}
        track={t03s7 as Track}
        look={{ blur: 0.9, brightness: 0.95 }}
        screen={<Cap src={`${FOOT}/clean-family-chat.mp4`} from={6.3} />}
      />
    ),
  },
  {
    // S8 the TV: OK on the video, it opens big ("Aha!")
    at: 18.0,
    to: 18.95,
    cam: { amp: 4, roll: 0.4, seed: 38, push: [1.0, 1.03] },
    body: (
      <TvClose focus={[960, 500]} zoom={1.0} zoomEnd={1.08} turn={-9} durationInFrames={s(0.95)}>
        <Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={0.5} />
      </TvClose>
    ),
  },
  {
    // S9 the bangled hand holds Right, the seek bar running on the TV
    at: 18.95,
    to: 21.6,
    cam: { amp: 0, roll: 0, seed: 39, push: [1.12, 1.18], origin: "50% 45%" },
    body: (
      <Plate
        src={`${FOOT}/gen-s7-shoulder.mp4`}
        from={3.3}
        rate={0.9}
        track={t03s7 as Track}
        look={{ blur: 1.1, brightness: 0.95 }}
        screen={<Cap src="assets/footage/02-tv-remote/clean-seek.mp4" from={3.6} />}
      />
    ),
  },
  {
    // S10 the picture lands later in the video and plays at once, seen from the side
    at: 21.6,
    to: 24.2,
    cam: { amp: 3.5, roll: 0.35, seed: 40, push: [1.0, 1.04] },
    body: (
      <TvClose focus={[960, 470]} zoom={1.12} zoomEnd={1.2} turn={18} tilt={2} durationInFrames={s(2.6)}>
        <Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={4} />
      </TvClose>
    ),
  },
  {
    // S11 the bangled hand sets the remote down on the sofa arm: mic drop
    at: 24.2,
    to: MUSIC_STOP,
    cam: { amp: 0, roll: 0, seed: 41, push: [1.04, 1.08] },
    body: (
      <Plate
        src={`${FOOT}/gen-s11-setdown.mp4`}
        from={0.1}
        rate={1.12}
        track={t03s11 as Track}
        look={{ blur: 1.6, brightness: 0.95 }}
        screen={<Cap src="assets/footage/01-sheru-boss/clean-playing.mp4" from={2.8} />}
      />
    ),
  },
  {
    // S12 POV back on your phone, slow push in (shame); the laugh runs into the end card
    at: MUSIC_STOP,
    to: END,
    cam: { amp: 0, roll: 0, seed: 42, push: [1.22, 1.42], origin: "52% 62%" },
    body: (
      <Plate
        src={`${FOOT}/gen-s3-tiltup.mp4`}
        from={0.55}
        rate={0.2}
        track={t03phone as Track}
        matte={`${FOOT}/matte-s3-phone.webm`}
        size={[620, 1290]}
        look={phoneLook}
        screen={<Screen />}
      />
    ),
  },
];

/** POV box, top: black on white, 12 px radius, 0 to 3.2 s. */
const Pov: React.FC = () => (
  <AbsoluteFill style={{ alignItems: "center", paddingTop: 300 }}>
    <div
      style={{
        maxWidth: 900,
        padding: "14px 26px 10px",
        borderRadius: 12,
        background: "#fff",
        color: "#111",
        fontFamily: "Anek Malayalam",
        fontWeight: 700,
        fontSize: 46,
        lineHeight: 1.25,
        textAlign: "center",
      }}
    >
      POV: കല്യാണ വീഡിയോ ഫാമിലി ഗ്രൂപ്പിൽ വന്നു
    </div>
  </AbsoluteFill>
);

/** Subtitles: Malayalam (Anek Malayalam SemiBold 44 px), English under it, at y 1440. */
const Subs: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const t = frame / fps;
  const l = [...cues.lines].reverse().find((x) => t >= x.at - 0.05 && t < x.at + x.dur + 0.3);
  if (!l) return null;
  return (
    <div style={{ position: "absolute", left: 70, right: 70, top: 1440, textAlign: "center", textShadow: "0 2px 12px rgba(0,0,0,0.75), 0 0 3px rgba(0,0,0,0.6)" }}>
      <div style={{ fontFamily: "Anek Malayalam", fontWeight: 600, fontSize: 48, lineHeight: 1.3, color: "#fff" }}>{l.text}</div>
      {l.gloss ? (
        <div style={{ marginTop: 6, fontFamily: "Anek Latin", fontWeight: 400, fontSize: 31, color: "rgba(255,255,255,0.82)" }}>{l.gloss}</div>
      ) : null}
    </div>
  );
};

/** "TMPlayer" small and plain under the subtitle as Amma says the name. */
const Name: React.FC = () => (
  <AbsoluteFill style={{ alignItems: "center", paddingTop: 1180 }}>
    <div style={{ fontFamily: "Anek Latin", fontWeight: 600, fontSize: 58, color: "#fff", letterSpacing: "0.01em", textShadow: "0 3px 16px rgba(0,0,0,0.7)" }}>
      TMPlayer
    </div>
  </AbsoluteFill>
);

const Soundtrack: React.FC = () => {
  const talk = duck(speech(cues), 10);
  const bed = env([
    [MUSIC_IN, -22],
    [MUSIC_IN + 0.15, -15],
    [18.1, -15],
    [18.3, -21],
    [19.2, -16],
    [MUSIC_STOP - 0.06, -16],
    [MUSIC_STOP, -60],
  ]);
  return (
    <>
      <Voice cues={cues} gain={1} gains={{ L01: -3 }} />
      <Snd src="audio/music-styles/03-family-skit.mp3" at={MUSIC_IN} from={MUSIC_IN + MUSIC_OFFSET} dur={MUSIC_STOP - MUSIC_IN} gain={(t) => bed(t) * talk(t)} />
      {/* the room: fan, the kitchen behind Amma's first call, a cooker far off */}
      <Snd src={`${SFX}/room-tone-loop.mp3`} at={0} loop gain={-24} dur={END + 2} />
      <Snd src={`${SFX}/low-electricity-hum-fan-standin.mp3`} at={0} gain={-33} dur={END} />
      <Snd src={`${SFX}/frying-pan-kitchen.mp3`} at={0} gain={env([[0, -30], [3, -30], [5.5, -44]])} dur={6} />
      <Snd src={`${SFX}/gas-stove-hum-kitchen.mp3`} at={0} gain={-38} dur={12} />
      {/* S2 tap, the video's tinny sound from the phone */}
      <Snd src={`${UI}/X18-soft-tap.ogg`} at={2.9} gain={-14} />
      <Snd src={`${SFX}/big-crowd-talking-loop.mp3`} at={3.0} gain={env([[3, -40], [3.3, -31], [5.6, -31], [5.75, -50]])} dur={2.8} />
      <Snd src={`${SFX}/whoosh-air.mp3`} at={6.2} onset={0.43} rate={0.6} gain={-30} />
      {/* S5/S6 bangles and the catch */}
      <Snd src={`${UI}/X13-glass-tap.ogg`} at={12.85} gain={-20} rate={1.3} />
      <Snd src={`${UI}/X13-glass-tap.ogg`} at={12.95} gain={-24} rate={1.6} />
      <Snd src={`${SFX}/remote-drop-click.mp3`} at={MUSIC_IN - 0.05} onset={0.203} gain={-15} />
      <Snd src={`${UI}/X13-glass-tap.ogg`} at={MUSIC_IN} gain={-22} rate={1.45} />
      {/* S7, S8 presses */}
      <Snd src={`${UI}/X5-dpad-tick.ogg`} at={16.8} gain={-12} />
      <Snd src={`${UI}/X6-ok-click.ogg`} at={17.95} gain={-9} />
      <Snd src={`${SFX}/restaurant-crowd-murmur.mp3`} at={18.0} from={5} gain={env([[18, -40], [18.2, -26], [18.95, -30], [19.2, -42]])} dur={1.4} />
      {/* S9 held Right */}
      {[0, 0.35, 0.68, 1.0, 1.3, 1.6, 1.88, 2.15].map((d) => (
        <Snd key={d} src={`${UI}/X5-dpad-tick.ogg`} at={19.2 + d} gain={-17} />
      ))}
      <Snd src={`${SFX}/restaurant-crowd-murmur.mp3`} at={21.6} from={9} gain={env([[21.6, -40], [21.8, -30], [24.1, -30], [24.3, -44]])} dur={2.8} />
      {/* S11 mic drop on the sofa arm */}
      <Snd src={`${SFX}/remote-drop-click.mp3`} at={25.0} onset={0.203} gain={-13} />
      <Snd src={`${UI}/X19-soft-thump.ogg`} at={25.0} gain={-14} />
      {/* S12 the family laughs, into the end card */}
      <Snd src={`${SFX}/crowd-laugh.mp3`} at={32.1} onset={0.116} gain={env([[32, -17], [END + 1.2, -19], [END + 1.9, -40]])} dur={END + 1.95 - 32.1} />
    </>
  );
};

export const StyleFamilySkit: React.FC = () => {
  const { fps } = useVideoConfig();
  return (
    <AbsoluteFill style={{ background: "#000" }}>
      <AbsoluteFill style={{ filter: "contrast(0.9) brightness(1.05) saturate(1.06) sepia(0.12)" }}>
        {shots.map((sh, i) => (
          <Sequence key={i} from={Math.round(sh.at * fps)} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
            <Camera {...sh.cam} durationInFrames={Math.round((sh.to - sh.at) * fps)}>
              {sh.body}
            </Camera>
          </Sequence>
        ))}
      </AbsoluteFill>
      <Wash color="#1f1a10" mode="lighten" opacity={0.7} />
      <Wash color="#c9cf74" mode="soft-light" opacity={0.14} />
      <Grain amount={0.12} seed={3} />
      <Sequence durationInFrames={s(3.2)}>
        <Pov />
      </Sequence>
      <Sequence durationInFrames={s(END)}>
        <Subs />
      </Sequence>
      <Sequence from={s(27.05)} durationInFrames={s(MUSIC_STOP - 27.05) - 2}>
        <Name />
      </Sequence>
      <LogoBug from={MUSIC_IN} until={END} />
      <Sequence from={s(END)}>
        <InkEndCard ml />
      </Sequence>
      <Soundtrack />
    </AbsoluteFill>
  );
};
