import React from "react";
import { AbsoluteFill, Img, interpolate, Sequence, spring, staticFile, useCurrentFrame, useVideoConfig, Easing } from "remotion";
import type { Caption } from "@remotion/captions";
import { brand } from "../brand";
import { EndCard } from "../components/EndCard";
import { Sfx, sfx } from "../fx/audio";
import { Enter, Shot } from "../fx/motion";
import { f } from "../fx/time";
import {
  CardBg,
  Chip,
  Clay,
  Clip,
  Counter,
  FocusRing,
  Plate,
  quadTransform,
  Text,
  TV_CARDS,
  TvChats,
  TvSpace,
} from "../fx/visuals";
import captionData from "../captions/trailer.json";
import { Master } from "./Master";

export const TRAILER_FRAMES = 60 * 30;
const words = captionData as Caption[];

const C5 = "assets/captures/trailer-C5.webp";
const art = (n: string) => `assets/art/${n}.png`;
const inOut = Easing.inOut(Easing.cubic);

/** Shot 1 closes by pushing into the TV panel: the TV Home grows from the panel's rect to full frame. */
const ZoomThrough: React.FC = () => {
  const frame = useCurrentFrame();
  const { durationInFrames } = useVideoConfig();
  const start = durationInFrames - 12 - 10;
  const p = interpolate(frame, [start, start + 10], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: inOut });
  const s = 0.45 + 0.55 * p;
  return (
    <AbsoluteFill style={{ opacity: interpolate(frame, [start, start + 3], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp" }) }}>
      <div
        style={{
          position: "absolute",
          left: 516 * (1 - p),
          top: 216 * (1 - p),
          width: 1920,
          height: 1080,
          transformOrigin: "0 0",
          transform: `scale(${s})`,
          overflow: "hidden",
          boxShadow: "0 0 80px rgba(121, 208, 245, 0.6)",
        }}
      >
        <div style={{ position: "absolute", inset: 0, transform: "scale(1.1)" }}>
          <TvChats />
        </div>
      </div>
    </AbsoluteFill>
  );
};

/** The focused card grows to the full player frame (shared element feel). */
const CardToPlayer: React.FC<{ start: number }> = ({ start }) => {
  const frame = useCurrentFrame();
  const p = interpolate(frame, [start, start + 10], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: inOut });
  const [x, y, w, h] = TV_CARDS.family;
  return (
    <div
      style={{
        position: "absolute",
        left: x * (1 - p),
        top: y * (1 - p),
        width: w + (1920 - w) * p,
        height: h + (1080 - h) * p,
        borderRadius: 22 * (1 - p),
        overflow: "hidden",
        opacity: p > 0 ? 1 : 0,
      }}
    >
      <Img src={staticFile(C5)} style={{ width: "100%", height: "100%", objectFit: "cover" }} />
    </div>
  );
};

const Still: React.FC<{ src: string; from?: number; to?: number; panX?: number; blur?: number; dim?: number; children?: React.ReactNode }> = ({
  src,
  from = 1,
  to = 1.1,
  panX = 0,
  blur = 0,
  dim = 0,
  children,
}) => {
  const frame = useCurrentFrame();
  const { durationInFrames } = useVideoConfig();
  const t = frame / durationInFrames;
  return (
    <AbsoluteFill style={{ overflow: "hidden", background: "#0C0E10" }}>
      <Img
        src={staticFile(src)}
        style={{
          width: "100%",
          height: "100%",
          objectFit: "cover",
          transform: `translateX(${panX * t}px) scale(${from + (to - from) * t})`,
          filter: blur ? `blur(${blur}px)` : undefined,
        }}
      />
      {dim ? <AbsoluteFill style={{ background: `rgba(0, 0, 0, ${dim})` }} /> : null}
      {children}
    </AbsoluteFill>
  );
};

const Scrub: React.FC = () => {
  const frame = useCurrentFrame();
  const { durationInFrames } = useVideoConfig();
  const p = interpolate(frame, [6, durationInFrames - 14], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp", easing: inOut });
  const x0 = 66 + (1854 - 66) * 0.484;
  const x = x0 + (66 + (1854 - 66) * 0.84 - x0) * p;
  return (
    <>
      <div style={{ position: "absolute", left: 66, top: 888, width: x - 66, height: 8, borderRadius: 4, background: "#79D0F5" }} />
      <div style={{ position: "absolute", left: x - 17, top: 876, width: 34, height: 34, borderRadius: 17, background: "#fff", boxShadow: "0 0 24px #79D0F5" }} />
      <div
        style={{
          position: "absolute",
          left: x - 170,
          top: 640,
          width: 340,
          height: 191,
          borderRadius: 18,
          overflow: "hidden",
          border: "5px solid #fff",
          boxShadow: "0 14px 40px rgba(0,0,0,0.5)",
        }}
      >
        <Img src={staticFile(C5)} style={{ width: "100%", height: "100%", objectFit: "cover", objectPosition: `${20 + 60 * p}% 50%`, transform: "scale(1.6)" }} />
      </div>
    </>
  );
};

const PLATFORMS = ["Android TV", "Fire TV", "Android", "iPhone and iPad", "Windows", "macOS", "Linux", "Web (beta)"];

export const Trailer: React.FC = () => {
  const v1 = "assets/veo/trailer-V1.mp4";
  return (
    <Master name="trailer" words={words} frames={TRAILER_FRAMES}>
      {/* 1: remote press, the TV blooms, we push into it */}
      <Shot at={0} until={2}>
        <Clip src={v1} from={1} push={[1, 1.07]} origin="45% 45%" />
        <ZoomThrough />
        <div style={{ position: "absolute", left: 110, bottom: 150 }}>
          <Plate size={80} delay={6}>
            Your Telegram videos
          </Plate>
        </div>
      </Shot>
      {/* 2: TV home, completes the line */}
      <Shot at={2} until={5}>
        <TvSpace scale={1.1} origin="50% 50%">
          <div style={{ position: "absolute", inset: 0, transform: "scale(1)" }}>
            <TvChats />
          </div>
        </TvSpace>
        <div style={{ position: "absolute", left: 110, bottom: 150 }}>
          <Plate size={80} delay={2}>
            on the TV.
          </Plate>
        </div>
      </Shot>
      {/* 3: logo lockup on the card with clay */}
      <Shot at={5} until={10.5} enter="zoom" enterFrames={9}>
        <CardBg />
        <Clay src={art("A1-cover-raw")} size={900} x={400} y={-20} />
        <AbsoluteFill style={{ justifyContent: "center", paddingLeft: 140 }}>
          <div style={{ display: "flex", flexDirection: "column", gap: 28, alignItems: "flex-start" }}>
            <LogoPop />
            <Text size={150} align="left" color={brand.accent} delay={4}>
              TMPlayer
            </Text>
            <Text size={64} align="left" delay={34}>
              Free and open source
            </Text>
          </div>
        </AbsoluteFill>
      </Shot>
      {/* 4: QR scan, V2 with C2 corner pinned on the TV panel */}
      <Shot at={10.5} until={14.5}>
        <Clip src="assets/veo/trailer-V2.mp4" from={2} push={[1, 1.06]} origin="65% 38%">
          <div
            style={{
              position: "absolute",
              left: 0,
              top: 0,
              width: 1920,
              height: 1080,
              transformOrigin: "0 0",
              transform: quadTransform(1920, 1080, [
                [873, 189],
                [1695, 141],
                [1695, 645],
                [873, 636],
              ]),
            }}
          >
            <Img src={staticFile("assets/captures/trailer-C2.png")} style={{ width: "100%", height: "100%", objectFit: "cover", opacity: 0.96 }} />
          </div>
        </Clip>
        <div style={{ position: "absolute", left: 110, top: 80 }}>
          <Plate size={84} delay={4}>
            1. Scan the QR code
          </Plate>
        </div>
      </Shot>
      {/* 5: pick a chat */}
      <Shot at={14.5} until={16.5}>
        <TvSpace scale={1.1}>
          <TvChats>
            <FocusRing stops={[TV_CARDS.studyHub, TV_CARDS.studyHub, TV_CARDS.weekend, TV_CARDS.weekend, TV_CARDS.family]} times={[0, 10, 16, 34, 40]} />
          </TvChats>
        </TvSpace>
        <div style={{ position: "absolute", left: 110, bottom: 150 }}>
          <Plate size={80} delay={2}>
            2. Pick a chat
          </Plate>
        </div>
      </Shot>
      {/* 6: grid, OK, player */}
      <Shot at={16.5} until={20.5}>
        <TvSpace scale={1.1}>
          <TvChats>
            <FocusRing stops={[TV_CARDS.family]} times={[0]} />
            <CardToPlayer start={36} />
          </TvChats>
        </TvSpace>
        <div style={{ position: "absolute", left: 110, bottom: 150 }}>
          <Plate size={80} delay={2}>
            3. Press play
          </Plate>
        </div>
      </Shot>
      {/* 7: scrub ahead */}
      <Shot at={20.5} until={23.5}>
        <Still src={C5} from={1} to={1.03}>
          <Scrub />
        </Still>
        <div style={{ position: "absolute", left: 110, top: 80 }}>
          <Plate size={78} delay={2}>
            Skip ahead. It loads from there.
          </Plate>
        </div>
      </Shot>
      {/* 8: format chips over the blurred player */}
      <Shot at={23.5} until={29.5}>
        <BlurReveal />
        <AbsoluteFill style={{ justifyContent: "center", alignItems: "center", paddingBottom: 90 }}>
          <div style={{ display: "flex", flexWrap: "wrap", gap: 28, justifyContent: "center", width: 1300 }}>
            {["MKV", "HEVC", "Dolby", "DTS", "Subtitles", "Audio tracks"].map((c, i) => (
              <Chip key={c} delay={8 + i * 18} size={78} tone={i % 2 ? "card" : "accent"}>
                {c}
              </Chip>
            ))}
          </div>
        </AbsoluteFill>
      </Shot>
      {/* 9: series, continue watching */}
      <Shot at={29.5} until={34.5} enter="slideLeft" enterFrames={9}>
        <SeriesShot />
        <div style={{ position: "absolute", left: 110, top: 80 }}>
          <Plate size={74} delay={2}>
            Series in order. Back where you stopped.
          </Plate>
        </div>
      </Shot>
      {/* 10: montage */}
      <Shot at={34.5} until={36.5} enter="whip" enterFrames={7}>
        <Clip src="assets/veo/trailer-V3.mp4" from={1} push={[1.02, 1.1]} origin="70% 50%" />
      </Shot>
      <Shot at={36.5} until={38.5} enter="whip" enterFrames={7}>
        <Clip src="assets/stock/trailer-S1.mp4" from={2} push={[1, 1.08]} />
      </Shot>
      <Shot at={38.5} until={41} enter="whip" enterFrames={7}>
        <CardBg />
        <Clay src={art("A2-s3-raw")} size={820} x={480} y={20} />
        <AbsoluteFill style={{ paddingLeft: 110, justifyContent: "center" }}>
          <div style={{ display: "flex", flexDirection: "column", gap: 26, alignItems: "flex-start", width: 1000 }}>
            <Text size={104} align="left" color={brand.accent}>
              8 platforms.
            </Text>
            <Text size={104} align="left" delay={10}>
              22 languages.
            </Text>
            <div style={{ display: "flex", flexWrap: "wrap", gap: 14, maxWidth: 1000, paddingBottom: 60 }}>
              {PLATFORMS.map((p, i) => (
                <Chip key={p} size={44} delay={i * 5} tone={i % 3 === 0 ? "accent" : "card"}>
                  {p}
                </Chip>
              ))}
            </div>
          </div>
        </AbsoluteFill>
      </Shot>
      {/* 11: privacy, breakdown */}
      <Shot at={41} until={49} enter="fade" enterFrames={9}>
        <CardBg />
        <Clay src={art("A3-illustration-raw")} size={900} x={480} y={-30} drift={8} delay={4} />
        <AbsoluteFill style={{ paddingLeft: 120, justifyContent: "center" }}>
          <div style={{ display: "flex", flexDirection: "column", gap: 30, alignItems: "flex-start", paddingBottom: 80 }}>
            <Text size={96} align="left" delay={6}>
              Signs in as you
            </Text>
            <Text size={96} align="left" delay={f(44.3 - 41)} color={brand.accent}>
              No TMPlayer server
            </Text>
            <Text size={96} align="left" delay={f(46.1 - 41)}>
              No ads of our own*
            </Text>
          </div>
        </AbsoluteFill>
        <div style={{ position: "absolute", left: 120, right: 120, bottom: 190 }}>
          <Text size={32} weight={600} align="left" delay={f(46.4 - 41)}>
            *Telegram's sponsored messages still appear in public channels, as Telegram requires.
          </Text>
        </div>
      </Shot>
      {/* 12: counter */}
      <Shot at={49} until={53} enter="fade" enterFrames={9}>
        <CardBg />
        <AbsoluteFill style={{ justifyContent: "center", alignItems: "center", gap: 16, paddingBottom: 90 }}>
          <Text size={260} color={brand.accent}>
            <Counter to={33900} seconds={1.2} format={(n) => `${(n / 1000).toFixed(1)}K`} />
          </Text>
          <Text size={84} delay={6}>
            downloads
          </Text>
          <Text size={56} weight={600} delay={f(2)} style={{ marginTop: 20 }}>
            282 stars on GitHub
          </Text>
        </AbsoluteFill>
      </Shot>
      {/* 13: end card */}
      <Shot at={53} until={60} enter="fade" enterFrames={9} last>
        <EndCard art={art("A4-s5-raw")} extra={["Free and open source, GPL-3.0"]} />
      </Shot>

      {/* sound effects */}
      <Sfx at={0.4} id={sfx.remote} />
      <Sfx at={0.6} id={sfx.tvOn} volume={0.35} />
      <Sfx at={5.2} id={sfx.pop} />
      <Sfx at={14.1} id={sfx.chime} />
      <Sfx at={14.83} id={sfx.tick} />
      <Sfx at={15.63} id={sfx.tick} />
      <Sfx at={17.7} id={sfx.ok} />
      <Sfx at={18.1} id={sfx.whoosh} volume={0.4} />
      <Sfx at={20.7} id={sfx.scrub} volume={0.45} />
      {[0, 1, 2, 3, 4, 5].map((i) => (
        <Sfx key={i} at={23.5 + (8 + i * 18) / 30} id={sfx.chip} volume={0.45} />
      ))}
      <Sfx at={29.8} id={sfx.tick} />
      <Sfx at={34.5} id={sfx.whoosh} volume={0.35} />
      <Sfx at={36.5} id={sfx.whoosh} volume={0.35} />
      <Sfx at={41.3} id={sfx.lock} />
      <Sfx at={49.0} id={sfx.counter} volume={0.4} />
      <Sfx at={51.0} id={sfx.sparkle} volume={0.4} />
      <Sfx at={53.2} id={sfx.pop} />
    </Master>
  );
};

const LogoPop: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const p = spring({ frame, fps, config: { damping: 12, stiffness: 170 } });
  return (
    <Img
      src={staticFile(brand.logo)}
      style={{ width: 220, height: 220, borderRadius: 50, transform: `scale(${interpolate(p, [0, 1], [0.9, 1])})`, opacity: Math.min(1, p * 2), boxShadow: "0 20px 50px rgba(0,31,40,0.3)" }}
    />
  );
};

const BlurReveal: React.FC = () => {
  const frame = useCurrentFrame();
  const blur = interpolate(frame, [20, 140, 150, 178], [14, 12, 12, 0], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });
  return <Still src={C5} from={1.06} to={1.1} blur={blur} dim={0.28} />;
};

const SeriesShot: React.FC = () => {
  const frame = useCurrentFrame();
  const { durationInFrames } = useVideoConfig();
  const swap = Math.round(durationInFrames * 0.55);
  const [nx, ny, nw, nh] = TV_CARDS.nature;
  const scale = interpolate(frame, [0, swap], [1.05, 1.25], { extrapolateRight: "clamp" });
  return (
    <>
      <TvSpace scale={scale} origin={`${nx + nw / 2}px ${ny + nh / 2}px`}>
        <TvChats>
          <FocusRing stops={[TV_CARDS.studyHub, TV_CARDS.nature]} times={[0, 14]} />
        </TvChats>
      </TvSpace>
      <Sequence from={swap} layout="none">
        <Enter kind="fade" frames={8}>
          <Still src={C5} from={1} to={1.05} />
        </Enter>
      </Sequence>
    </>
  );
};
