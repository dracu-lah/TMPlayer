// Word level captions for the chosen voiceovers: node transcribe.mjs
import path from "node:path";
import {execFileSync} from "node:child_process";
import {writeFileSync, mkdirSync} from "node:fs";
import {installWhisperCpp, downloadWhisperModel, transcribe, toCaptions} from "@remotion/install-whisper-cpp";

const to = path.join(process.cwd(), "whisper.cpp");
await installWhisperCpp({to, version: "1.5.5"});
await downloadWhisperModel({model: "medium.en", folder: to});
mkdirSync("src/captions", {recursive: true});
for (const v of ["trailer", "short-04-wont-play", "short-05-how-it-works", "short-06-open-source"]) {
  const wav = `public/audio/vo/${v}.wav`;
  const tmp = path.join(to, `${v}-16k.wav`);
  execFileSync("ffmpeg", ["-y", "-v", "error", "-i", wav, "-ar", "16000", "-ac", "1", tmp]);
  const out = await transcribe({model: "medium.en", whisperPath: to, whisperCppVersion: "1.5.5", inputPath: tmp, tokenLevelTimestamps: true});
  const {captions} = toCaptions({whisperCppOutput: out});
  writeFileSync(`src/captions/${v}.raw.json`, JSON.stringify(captions, null, 2));
  console.log(v, captions.length);
}
