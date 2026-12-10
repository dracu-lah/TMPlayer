import React from "react";
import type { Caption } from "@remotion/captions";
import { brand } from "../brand";
import { EndCard } from "../components/EndCard";
import { Sfx, sfx } from "../fx/audio";
import { Shake, Shot } from "../fx/motion";
import { CardBg, Chip, Clay, clayY, Clip, Body, Phone, Plate, Text } from "../fx/visuals";
import captionData from "../captions/short-04-wont-play.json";
import { Master } from "./Master";

export const SHORT04_FRAMES = 27 * 30;
const words = captionData as Caption[];
const art = (n: string) => `assets/art/${n}.png`;

const Step: React.FC<{ n: string; title: React.ReactNode; small: string; tint?: "accent" | "ink" }> = ({ n, title, small, tint = "accent" }) => (
  <Body gap={18}>
    <Chip size={64} tone={tint}>
      {n}
    </Chip>
    <Text size={92} delay={4} style={{ maxWidth: 930 }}>
      {title}
    </Text>
    <Text size={46} weight={600} delay={10} color={brand.accent}>
      {small}
    </Text>
  </Body>
);

export const Short04: React.FC = () => (
  <Master name="short-04-wont-play" words={words} frames={SHORT04_FRAMES}>
    {/* 1 hook */}
    <Shot at={0} until={2}>
      <Shake at={36}>
        <Clip src="assets/veo/short-04-V4.mp4" from={1} push={[1, 1.08]} />
      </Shake>
      <Body justify="center">
        <Plate slam size={116} style={{ textAlign: "center" }}>
          Telegram video won't play?
        </Plate>
      </Body>
    </Shot>
    {/* 2 */}
    <Shot at={2} until={3.5} enter="wipeUp" enterFrames={8}>
      <CardBg />
      <Clay src={art("A5-s1-raw")} size={780} y={clayY} />
      <Body>
        <Text size={104}>Here's usually why.</Text>
      </Body>
    </Shot>
    {/* 3 black screen */}
    <Shot at={3.5} until={9} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <Clay src={art("A6-s2-raw")} size={780} y={clayY} />
      <Step n="1" title="Black screen, sound plays" small="Often HEVC (H.265)" />
    </Shot>
    {/* 4 no sound */}
    <Shot at={9} until={14} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <Clay src={art("A7-s3-raw")} size={780} y={clayY} />
      <Step n="2" title="No sound" small="Dolby Digital (AC-3), E-AC-3 or DTS" />
    </Shot>
    {/* 5 browser */}
    <Shot at={14} until={18.5} enter="slideLeft" enterFrames={9}>
      <CardBg />
      <Clay src={art("A8-s4-raw")} size={780} y={clayY} />
      <Step n="3" title={'"Can\'t be played here"'} small="Browsers don't play MKV" tint="ink" />
    </Shot>
    {/* 6 solved */}
    <Shot at={18.5} until={20.5} enter="zoom" enterFrames={8}>
      <CardBg />
      <Clay src={art("A4-s5-raw")} size={780} y={clayY} delay={2} />
      <Body>
        <Text size={104}>TMPlayer plays all three.</Text>
      </Body>
    </Shot>
    <Shot at={20.5} until={23}>
      <CardBg />
      <Body gap={36}>
        <Text size={110}>No converting.</Text>
        <Phone width={470}>
          <Clip src="assets/stock/short-04-S2.mp4" from={2} push={[1, 1.08]} />
          <div style={{ position: "absolute", left: 0, right: 0, bottom: 40, display: "flex", flexWrap: "wrap", gap: 12, justifyContent: "center", padding: "0 16px" }}>
            {["MKV", "HEVC", "Dolby", "DTS"].map((c, i) => (
              <Chip key={c} size={30} delay={6 + i * 6} tone="card">
                {c}
              </Chip>
            ))}
          </div>
        </Phone>
      </Body>
    </Shot>
    {/* 7 end card */}
    <Shot at={23} until={27} enter="fade" enterFrames={9} last>
      <EndCard extra={["Full guide: tmplayer.org/guides"]} />
    </Shot>

    <Sfx at={0.3} id={sfx.glassTap} />
    <Sfx at={1.2} id={sfx.error} volume={0.4} />
    <Sfx at={2.1} id={sfx.pop} />
    <Sfx at={3.6} id={sfx.hum} volume={0.3} />
    <Sfx at={9.0} id={sfx.scratch} volume={0.5} />
    <Sfx at={14.1} id={sfx.error} volume={0.4} />
    <Sfx at={18.7} id={sfx.ding} />
    <Sfx at={23.2} id={sfx.pop} />
  </Master>
);
