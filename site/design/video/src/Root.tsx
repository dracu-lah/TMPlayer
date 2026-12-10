import React from "react";
import { Composition } from "remotion";
import { FPS } from "./brand";
import { Placeholder } from "./components/Placeholder";

const Trailer: React.FC = () => <Placeholder label="Trailer" />;
const Short04: React.FC = () => <Placeholder label="Short 04" />;
const Short05: React.FC = () => <Placeholder label="Short 05" />;
const Short06: React.FC = () => <Placeholder label="Short 06" />;

export const RemotionRoot: React.FC = () => (
  <>
    <Composition id="Trailer" component={Trailer} width={1920} height={1080} fps={FPS} durationInFrames={60 * FPS} />
    <Composition id="Short04" component={Short04} width={1080} height={1920} fps={FPS} durationInFrames={30 * FPS} />
    <Composition id="Short05" component={Short05} width={1080} height={1920} fps={FPS} durationInFrames={30 * FPS} />
    <Composition id="Short06" component={Short06} width={1080} height={1920} fps={FPS} durationInFrames={30 * FPS} />
  </>
);
