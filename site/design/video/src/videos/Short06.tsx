import React from "react";
import { Img, interpolate, spring, staticFile, useCurrentFrame, useVideoConfig } from "remotion";
import type { Caption } from "@remotion/captions";
import { brand } from "../brand";
import { EndCard } from "../components/EndCard";
import { Sfx, sfx } from "../fx/audio";
import { Shot } from "../fx/motion";
import { f } from "../fx/time";
import { Body, Browser, CardBg, Clay, clayY, Counter, Crop, Plate, Rounded, Text } from "../fx/visuals";
import captionData from "../captions/short-06-open-source.json";
import { Master } from "./Master";

export const SHORT06_FRAMES = 22 * 30;
const words = captionData as Caption[];
const art = (n: string) => `assets/art/${n}.png`;

const RepoScroll: React.FC = () => {
  const frame = useCurrentFrame();
  const { durationInFrames, fps } = useVideoConfig();
  const t = interpolate(frame, [0, durationInFrames - 10], [0, 1], { extrapolateRight: "clamp" });
  const ring = spring({ frame: frame - Math.round(durationInFrames * 0.55), fps, config: { damping: 14 } });
  const k = 936 / 1080;
  return (
    <div style={{ position: "absolute", left: 0, top: -260 * t, width: 936 }}>
      <Img src={staticFile("assets/captures/short-06-C12.png")} style={{ width: 936, display: "block" }} />
      <div
        style={{
          position: "absolute",
          left: 768 * k,
          top: 800 * k,
          width: 262 * k,
          height: 44 * k,
          borderRadius: 14,
          border: "4px solid #E5262B",
          opacity: ring,
          transform: `scale(${interpolate(ring, [0, 1], [1.4, 1])})`,
        }}
      />
    </div>
  );
};

const Language: React.FC = () => {
  const frame = useCurrentFrame();
  const y = interpolate(frame, [0, 100], [0, -60], { extrapolateRight: "clamp" });
  return <Img src={staticFile("assets/captures/short-06-C13.png")} style={{ width: 936, display: "block", transform: `translateY(${y}px)` }} />;
};

export const Short06: React.FC = () => (
  <Master name="short-06-open-source" words={words} frames={SHORT06_FRAMES}>
    {/* 1 hook: three words, one per hit */}
    <Shot at={0} until={2.5}>
      <CardBg />
      <Clay src={art("A3-illustration-raw")} size={760} y={clayY + 300} delay={2} />
      <Body gap={14}>
        <Plate slam size={124} delay={f(0.2)} tone="accent">
          Free.
        </Plate>
        <Plate slam size={124} delay={f(0.95)}>
          Open source.
        </Plate>
        <Plate slam size={124} delay={f(2.1)} tone="accent">
          Private.
        </Plate>
      </Body>
    </Shot>
    {/* 2 the repository */}
    <Shot at={2.5} until={6.5} enter="slideUp" enterFrames={9}>
      <CardBg />
      <Body gap={10}>
        <Text size={120} color={brand.accent}>
          GPL-3.0
        </Text>
        <Text size={50} weight={600} delay={6}>
          Read it. Build it. Change it.
        </Text>
        <div style={{ marginTop: 40 }}>
          <Browser width={936} height={760}>
            <RepoScroll />
          </Browser>
        </div>
      </Body>
    </Shot>
    {/* 3 no account, no server */}
    <Shot at={6.5} until={11} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <Body gap={20}>
        <Text size={96}>No TMPlayer account</Text>
        <Text size={96} delay={f(8.1 - 6.5)} color={brand.accent}>
          No TMPlayer server
        </Text>
        <div style={{ marginTop: 50, position: "relative" }}>
          <Rounded width={936} height={527}>
            <Img src={staticFile("assets/captures/short-06-C2.png")} style={{ width: "100%", height: "100%", objectFit: "cover" }} />
          </Rounded>
          <Crop
            src="assets/art/A9-s1-raw.png"
            aspect={1}
            rect={[0.62, 0.5, 0.3, 0.42]}
            width={170}
            style={{ position: "absolute", right: -20, bottom: -90, maskImage: "radial-gradient(closest-side, #000 75%, transparent 100%)", WebkitMaskImage: "radial-gradient(closest-side, #000 75%, transparent 100%)" }}
          />
        </div>
      </Body>
    </Shot>
    {/* 4 no ads, footnote */}
    <Shot at={11} until={14} enter="fade" enterFrames={8}>
      <CardBg />
      <Clay src={art("A3-illustration-raw")} size={540} y={clayY + 140} />
      <Body gap={30}>
        <Text size={120}>No ads of our own*</Text>
        <Text size={38} weight={600} delay={f(0.4)} style={{ maxWidth: 900 }}>
          *Telegram's sponsored messages still appear in public channels, as Telegram requires.
        </Text>
      </Body>
    </Shot>
    {/* 5 languages and stars */}
    <Shot at={14} until={18} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <Body gap={10}>
        <Text size={104} color={brand.accent}>
          22 languages
        </Text>
        <div style={{ marginTop: 10 }}>
          <Browser width={936} height={640}>
            <Language />
          </Browser>
        </div>
        <Text size={54} delay={f(1.2)} style={{ marginTop: 20 }}>
          <Counter to={282} seconds={0.8} format={(n) => `${n}`} /> stars on GitHub. Thank you.
        </Text>
      </Body>
    </Shot>
    {/* 6 end */}
    <Shot at={18} until={22} enter="fade" enterFrames={9} last>
      <EndCard extra={["Source: github.com/dracu-lah/TMPlayer"]} />
    </Shot>

    <Sfx at={0.2} id={sfx.thump} />
    <Sfx at={0.95} id={sfx.thump} />
    <Sfx at={2.1} id={sfx.thump} />
    <Sfx at={3.0} id={sfx.keys} volume={0.3} />
    <Sfx at={10.6} id={sfx.lock} />
    <Sfx at={11.1} id={sfx.pop} />
    <Sfx at={18.6} id={sfx.sparkle} volume={0.4} />
    <Sfx at={18.1} id={sfx.pop} />
  </Master>
);
