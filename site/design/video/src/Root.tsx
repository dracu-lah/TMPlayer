import React from "react";
import { Composition, Folder } from "remotion";
import { FPS } from "./brand";
import { Trailer, TRAILER_FRAMES } from "./videos/Trailer";
import { Short04, SHORT04_FRAMES } from "./videos/Short04";
import { Short05, SHORT05_FRAMES } from "./videos/Short05";
import { Short06, SHORT06_FRAMES } from "./videos/Short06";
import { FAMILY_SKIT_FRAMES, StyleFamilySkit } from "./styles/StyleFamilySkit";
import { FAMILY_SKIT_ML_FRAMES, StyleFamilySkitMl } from "./styles/StyleFamilySkitMl";
import { FOUNDER_REPLY_FRAMES, StyleFounderReply } from "./styles/StyleFounderReply";
import { SHERU_FRAMES, StyleSheru } from "./styles/StyleSheru";
import { StyleTamilMass, TAMIL_MASS_FRAMES } from "./styles/StyleTamilMass";
import { StyleTvRemote, TV_REMOTE_FRAMES } from "./styles/StyleTvRemote";

export const RemotionRoot: React.FC = () => (
  <>
    <Composition id="Trailer" component={Trailer} width={1920} height={1080} fps={FPS} durationInFrames={TRAILER_FRAMES} />
    <Composition id="Short04" component={Short04} width={1080} height={1920} fps={FPS} durationInFrames={SHORT04_FRAMES} />
    <Composition id="Short05" component={Short05} width={1080} height={1920} fps={FPS} durationInFrames={SHORT05_FRAMES} />
    <Composition id="Short06" component={Short06} width={1080} height={1920} fps={FPS} durationInFrames={SHORT06_FRAMES} />
    <Folder name="Styles">
      <Composition id="StyleSheru" component={StyleSheru} width={1080} height={1920} fps={FPS} durationInFrames={SHERU_FRAMES} />
      <Composition id="StyleTamilMass" component={StyleTamilMass} width={1080} height={1920} fps={FPS} durationInFrames={TAMIL_MASS_FRAMES} />
      <Composition id="StyleTvRemote" component={StyleTvRemote} width={1080} height={1920} fps={FPS} durationInFrames={TV_REMOTE_FRAMES} />
      <Composition id="StyleFamilySkit" component={StyleFamilySkit} width={1080} height={1920} fps={FPS} durationInFrames={FAMILY_SKIT_FRAMES} />
      <Composition id="StyleFamilySkitMl" component={StyleFamilySkitMl} width={1080} height={1920} fps={FPS} durationInFrames={FAMILY_SKIT_ML_FRAMES} />
      <Composition id="StyleFounderReply" component={StyleFounderReply} width={1080} height={1920} fps={FPS} durationInFrames={FOUNDER_REPLY_FRAMES} />
    </Folder>
  </>
);
