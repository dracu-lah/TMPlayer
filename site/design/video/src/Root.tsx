import React from "react";
import { Composition } from "remotion";
import { FPS } from "./brand";
import { Trailer, TRAILER_FRAMES } from "./videos/Trailer";
import { Short04, SHORT04_FRAMES } from "./videos/Short04";
import { Short05, SHORT05_FRAMES } from "./videos/Short05";
import { Short06, SHORT06_FRAMES } from "./videos/Short06";

export const RemotionRoot: React.FC = () => (
  <>
    <Composition id="Trailer" component={Trailer} width={1920} height={1080} fps={FPS} durationInFrames={TRAILER_FRAMES} />
    <Composition id="Short04" component={Short04} width={1080} height={1920} fps={FPS} durationInFrames={SHORT04_FRAMES} />
    <Composition id="Short05" component={Short05} width={1080} height={1920} fps={FPS} durationInFrames={SHORT05_FRAMES} />
    <Composition id="Short06" component={Short06} width={1080} height={1920} fps={FPS} durationInFrames={SHORT06_FRAMES} />
  </>
);
