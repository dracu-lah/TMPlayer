import React from "react";
import { AbsoluteFill, Img, interpolate, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import type { Caption } from "@remotion/captions";
import { brand } from "../brand";
import { EndCard } from "../components/EndCard";
import { Sfx, sfx } from "../fx/audio";
import { Shot } from "../fx/motion";
import { Body, CardBg, Clay, clayY, Clip, Counter, Crop, Phone, Plate, Rounded, Text } from "../fx/visuals";
import captionData from "../captions/short-05-how-it-works.json";
import { Master } from "./Master";

export const SHORT05_FRAMES = 22 * 30;
const words = captionData as Caption[];
const art = (n: string) => `assets/art/${n}.png`;
const C10 = "assets/captures/short-05-C10.webp";

const Head: React.FC<{ n: string; title: string; small: string }> = ({ n, title, small }) => (
  <Body gap={14}>
    <Text size={104} color={brand.accent}>
      {`${n}. ${title}`}
    </Text>
    <Text size={46} weight={600} delay={8} style={{ maxWidth: 900 }}>
      {small}
    </Text>
  </Body>
);

/** Clay leaves upward while the next card rises in, both driven by the local frame. */
const SwapUp: React.FC<{ at: number; first: React.ReactNode; second: React.ReactNode }> = ({ at, first, second }) => {
  const frame = useCurrentFrame();
  const p = interpolate(frame, [at, at + 9], [0, 1], { extrapolateLeft: "clamp", extrapolateRight: "clamp" });
  const e = 1 - (1 - p) ** 3;
  return (
    <>
      <AbsoluteFill style={{ transform: `translateY(${-e * 1500}px)` }}>{first}</AbsoluteFill>
      <AbsoluteFill style={{ transform: `translateY(${(1 - e) * 1500}px)` }}>{second}</AbsoluteFill>
    </>
  );
};

const PhoneChats: React.FC = () => {
  const frame = useCurrentFrame();
  const { fps } = useVideoConfig();
  const W = 430;
  const headH = W * ((0.1 * 2400) / 1080);
  const rowsH = W * ((0.34 * 2400) / 1080);
  const tap = spring({ frame: frame - 62, fps, config: { damping: 20 } });
  return (
    <div style={{ position: "absolute", inset: 0, background: "#0C0E10" }}>
      <Crop src={C10} aspect={1080 / 2400} rect={[0, 0, 1, 0.1]} width={W} />
      <Crop src={C10} aspect={1080 / 2400} rect={[0, 0.33, 1, 0.34]} width={W} />
      <Crop src={C10} aspect={1080 / 2400} rect={[0, 0.93, 1, 0.07]} width={W} style={{ position: "absolute", bottom: 0 }} />
      <div
        style={{
          position: "absolute",
          left: W * 0.5 - 60 * tap,
          top: headH + rowsH * 0.82 - 60 * tap,
          width: 120 * tap,
          height: 120 * tap,
          borderRadius: 120,
          background: "rgba(121, 208, 245, 0.55)",
          opacity: 1 - Math.max(0, (tap - 0.6) / 0.4),
        }}
      />
    </div>
  );
};

const PlayerPhone: React.FC = () => {
  const frame = useCurrentFrame();
  const t = interpolate(frame, [0, 120], [0.35, 0.6], { extrapolateRight: "clamp" });
  return (
    <Clip src="assets/stock/short-05-S2.mp4" from={3} push={[1, 1.06]}>
      <div style={{ position: "absolute", left: 28, right: 28, bottom: 70, height: 8, borderRadius: 4, background: "rgba(255,255,255,0.35)" }}>
        <div style={{ width: `${t * 100}%`, height: "100%", borderRadius: 4, background: "#79D0F5" }} />
      </div>
      <div style={{ position: "absolute", left: "50%", top: "50%", marginLeft: -48, marginTop: -48, width: 96, height: 96, borderRadius: 48, background: "rgba(13,14,16,0.55)", display: "flex", alignItems: "center", justifyContent: "center", gap: 12 }}>
        <div style={{ width: 12, height: 40, borderRadius: 4, background: "#fff" }} />
        <div style={{ width: 12, height: 40, borderRadius: 4, background: "#fff" }} />
      </div>
    </Clip>
  );
};

export const Short05: React.FC = () => (
  <Master name="short-05-how-it-works" words={words} frames={SHORT05_FRAMES}>
    {/* 1 */}
    <Shot at={0} until={2}>
      <Clip src="assets/veo/short-05-V5.mp4" from={1} push={[1, 1.1]} />
      <Body justify="center">
        <Plate slam size={112} style={{ textAlign: "center" }}>
          Your Telegram videos on the TV
        </Plate>
      </Body>
    </Shot>
    {/* 2 */}
    <Shot at={2} until={3.5} enter="zoom" enterFrames={8}>
      <CardBg />
      <Clay src={art("A1-cover-raw")} size={780} y={clayY} />
      <Body gap={10}>
        <Text size={64} weight={600}>
          How TMPlayer works
        </Text>
        <Text size={150} color={brand.accent} delay={4}>
          <Counter to={3} seconds={0.7} format={(n) => `${Math.max(1, n)}`} /> steps
        </Text>
      </Body>
    </Shot>
    {/* 3 sign in */}
    <Shot at={3.5} until={8.5} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <SwapUp
        at={70}
        first={<Clay src={art("A9-s1-raw")} size={780} y={clayY} />}
        second={
          <Body justify="center" gap={0}>
            <div style={{ marginTop: 280 }}>
              <Rounded width={936} height={527}>
                <Img src={staticFile("assets/captures/short-05-C2.png")} style={{ width: "100%", height: "100%", objectFit: "cover" }} />
              </Rounded>
            </div>
          </Body>
        }
      />
      <Head n="1" title="Sign in" small="Scan a QR code, or use your phone number" />
    </Shot>
    {/* 4 pick a chat */}
    <Shot at={8.5} until={12.5} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <SwapUp
        at={30}
        first={<Clay src={art("A10-s2-raw")} size={780} y={clayY} />}
        second={
          <Body justify="center" gap={0}>
            <div style={{ marginTop: 230 }}>
              <Phone width={460}>
                <PhoneChats />
              </Phone>
            </div>
          </Body>
        }
      />
      <Head n="2" title="Pick a chat" small="Any chat or channel with videos" />
    </Shot>
    {/* 5 press play */}
    <Shot at={12.5} until={17.5} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <SwapUp
        at={52}
        first={<ZoomClay />}
        second={
          <Body justify="center" gap={0}>
            <div style={{ marginTop: 230 }}>
              <Phone width={460}>
                <PlayerPhone />
              </Phone>
            </div>
          </Body>
        }
      />
      <Head n="3" title="Press play" small="TV, phone, computer or web" />
    </Shot>
    {/* 6 end */}
    <Shot at={17.5} until={22} enter="fade" enterFrames={9} last>
      <EndCard extra={["Free and open source"]} />
    </Shot>

    <Sfx at={0.3} id={sfx.remote} />
    <Sfx at={0.5} id={sfx.tvOn} volume={0.35} />
    <Sfx at={2.1} id={sfx.pop} />
    <Sfx at={8.0} id={sfx.chime} />
    <Sfx at={11.0} id={sfx.tap} />
    <Sfx at={13.0} id={sfx.ok} />
    <Sfx at={13.3} id={sfx.whoosh} volume={0.4} />
    <Sfx at={17.6} id={sfx.pop} />
  </Master>
);

const ZoomClay: React.FC = () => {
  const frame = useCurrentFrame();
  const s = interpolate(frame, [0, 60], [1, 1.5], { extrapolateRight: "clamp" });
  return (
    <AbsoluteFill style={{ transform: `scale(${s})` }}>
      <Clay src={art("A2-s3-raw")} size={780} y={clayY} />
    </AbsoluteFill>
  );
};
