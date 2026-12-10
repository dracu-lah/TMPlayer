import { staticFile } from "remotion";
import { loadFont } from "@remotion/fonts";

/** Tokens read from site/design/social/build.py (the Instagram posts). */
export const brand = {
  card: "#ADE1F6",
  text: "#001F28",
  accent: "#00677F",
  onAccent: "#FFFFFF",
  fontFamily: "GSF",
  url: "tmplayer.org",
  legalUrl: "tmplayer.org/legal",
  disclaimer: "Unofficial, not affiliated with Telegram",
  logo: "assets/art/icon.png",
} as const;

export const FPS = 30;

/** 9:16 safe zone: keep text out of the top 250px and bottom 400px. */
export const SAFE_TOP = 250;
export const SAFE_BOTTOM = 400;

const weights = [
  { file: "fonts/gsf1.ttf", weight: "400" },
  { file: "fonts/gsf2.ttf", weight: "600" },
  { file: "fonts/gsf3.ttf", weight: "700" },
] as const;

// Google Sans Flex, loaded from public/fonts at module load (Studio and render).
for (const { file, weight } of weights) {
  loadFont({ family: brand.fontFamily, url: staticFile(file), weight }).catch(
    (e) => console.error("font load failed", file, e),
  );
}
