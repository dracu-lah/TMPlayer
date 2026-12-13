import fs from 'node:fs';
import path from 'node:path';

const apiKey = process.env.GEMINI_API_KEY || process.env.GOOGLE_AI_API_KEY;
if (!apiKey) {
  console.error("Error: GEMINI_API_KEY is not set in environment.");
  process.exit(1);
}

const mascotDir = path.resolve(import.meta.dirname, '..');
const outDir = path.join(mascotDir, 'blip_variations');
fs.mkdirSync(outDir, { recursive: true });

// Core aesthetic definition matching user's reference image [Image 1]
const STYLE_BASE = `Style: soft glossy 3D clay toy render, premium app 3D icon and character illustration. Material: smooth satin warm-cream plastic and clay casing (#EDE5D0 ivory), smooth rounded beveled edges, deep glossy black CRT convex screen, crisp rounded 3D white play button (#FFFFFF) in the center, and signature cute 3D chat bubbles in sky-blue/cyan and white attached to the top-right corner of the television casing. Clean solid white studio background, soft key lighting from top-left, soft blurred contact shadow directly underneath. Smooth fingerprint-free surface, chunky rounded shapes. No text, no watermark, professional character render.`;

export const BLIP_VARIATIONS = [
  {
    filename: "blip_01_mascot_classic.png",
    name: "Blip - Classic Full-Body Bot",
    category: "Core Mascot",
    desc: "The full-body clay robot mascot. Head is the exact rounded warm-cream CRT TV with dark screen, white play button, and cyan/white chat bubbles on the corner. Chubby cream-and-cyan robot body, stubby legs, waving friendly hello.",
    prompt: `An original cute mascot character for TMPlayer called Blip: a chubby, friendly retro-futuristic mini companion robot. The robot's head is a rounded vintage CRT television monitor with warm-cream ivory casing, a deep glossy black rounded square screen, and a clean white 3D play triangle in the center. Sprouting from the top-right corner of the TV head are two cute 3D chat speech bubbles: one sky-blue with a rounded screen inset and one white bubble behind it. The robot has a chubby rounded torso matching the cream-and-cyan palette, short stubby legs with cute boot feet, and rounded arms with mitten hands, cheerfully waving one hand at the camera. ${STYLE_BASE}`
  },
  {
    filename: "blip_02_emotive_face.png",
    name: "Blip - Emotive Winking Face",
    category: "Expressions",
    desc: "Blip expressing personality on screen: the dark CRT screen displays glowing cyan playful winking play-arrow eyes and a happy digital smile.",
    prompt: `A cute mascot character for TMPlayer called Blip: chubby retro robot with a warm-cream vintage TV monitor head, cyan and white 3D chat bubbles on the top-right corner. On the dark glossy CRT screen, the white play triangle is animated into expressive glowing cyan digital face features: one eye is a bright play triangle, the other eye is a playful wink, and a cute digital smile below them. Blip stands with hands on hips, looking cheerful and lively. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_03_couch_streamer.png",
    name: "Blip - Couch Streamer",
    category: "Role: Player & Streaming",
    desc: "Blip sitting comfortably on a soft navy-blue couch cushion with a popcorn tub and a mini TV remote, embodying effortless streaming.",
    prompt: `A cute mascot character for TMPlayer called Blip: the warm-cream CRT TV robot with dark screen, white play button, and cyan/white chat bubbles on the top-right corner. He is sitting comfortably cross-legged on a plush navy-blue couch cushion, holding a small matte-black TV remote control in one hand and balancing a cute striped popcorn bucket in his lap, happily watching media. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_04_telegram_messenger.png",
    name: "Blip - Telegram Cloud Streamer",
    category: "Role: Messaging & Cloud",
    desc: "Blip holding a glowing cyan paper airplane (nodding to Telegram), with a cloud of cyan and white 3D chat bubbles floating playfully around his head.",
    prompt: `A cute mascot character for TMPlayer called Blip: warm-cream TV robot with dark screen, white play button, and chat bubbles on the corner. He is holding a sleek glowing cyan paper airplane in both hands as if preparing to launch a video message into the cloud. Several miniature 3D speech bubbles in cyan and white float playfully above him. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_05_head_icon.png",
    name: "Blip - Iconic TV Head (App Logo)",
    category: "UI Icon / Badge",
    desc: "Refined character-head version of Image 1: the iconic warm-cream TV with white play button and cyan chat bubbles, slightly tilted with subtle expressive personality.",
    prompt: `An iconic 3D app icon and character bust for TMPlayer: a rounded retro-futuristic CRT television set in warm ivory cream casing with smooth rounded bevels. It has a glossy dark black rounded screen with a clean 3D white play button in the center. Two smooth 3D chat speech bubbles (one sky-blue with an inner frame, one soft white) are attached to the top-right corner. The TV is angled in a subtle three-quarter dynamic tilt with a gentle contact shadow underneath. Pure white studio background, ${STYLE_BASE}`
  },
  {
    filename: "blip_06_guardian_knight.png",
    name: "Blip - Guardian Knight",
    category: "Role: Security & No-Ads",
    desc: "Blip dressed as a brave knight with a polished golden shield emblazoned with the TMPlayer play-scrubber logo and a golden knight helmet under his arm.",
    prompt: `A cute mascot character for TMPlayer called Blip dressed as a noble streaming knight (like Stremio's Knight): the warm-cream TV bot wears a shiny medieval golden chainmail coif hood over his TV casing, has a tiny golden knight helmet with a cyan feather tucked under his arm, and proudly holds a polished golden knight's shield embossed with a glowing white-and-cyan play icon and scrubber bar. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_07_codec_scientist.png",
    name: "Blip - Codec Scientist",
    category: "Role: Settings & Tech",
    desc: "Blip in a miniature white lab coat with flip-up magnifying goggles, holding glowing HDMI and fiber cables with harmless cyan sparks.",
    prompt: `A cute mascot character for TMPlayer called Blip as a mad video scientist (like Stremio's Scientist): the warm-cream TV robot wears a miniature white lab coat with a purple tie, has flip-up brass technician goggles resting on top of his cream TV casing, and holds a bundle of glowing cyan video cables and a tiny glass flask of bubbling magenta liquid. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_08_welcome_guide.png",
    name: "Blip - Welcome Guide",
    category: "Role: Onboarding",
    desc: "Blip in a scout vest, pointing enthusiastically toward a floating glowing holographic 'Welcome to TMPlayer' play badge.",
    prompt: `A cute mascot character for TMPlayer called Blip as an enthusiastic onboarding guide: the warm-cream TV robot wears a stylish cyan scout vest with a small golden play badge, smiling brightly on his screen, waving with one hand and pointing toward a glowing holographic cyan sign that has a play button on it. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_09_cinema_3d.png",
    name: "Blip - 3D Cinema Fanatic",
    category: "Fun & Thematic",
    desc: "Blip wearing classic red-and-cyan 3D glasses across his CRT screen, holding a golden movie ticket and popcorn.",
    prompt: `A cute mascot character for TMPlayer called Blip: the warm-cream TV robot wearing retro 3D anaglyph glasses (one red lens, one cyan lens) positioned across his dark CRT screen. He is holding a golden cinema admission ticket with an embossed play icon in one hand and smiling happily with animated glowing cyan eyes. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_10_midnight_oled.png",
    name: "Blip - Midnight Edition (Dark Mode)",
    category: "Theme Variation",
    desc: "Dark mode variation: deep matte-titanium charcoal casing with glowing electric-cyan chat bubbles and intense glowing screen for OLED displays.",
    prompt: `A sleek dark-mode edition of TMPlayer mascot Blip: the rounded TV robot casing is made of matte dark titanium charcoal (#16181D) with smooth rounded bevels. The screen is pitch-black with a vibrant glowing neon cyan play triangle in the center. The 3D chat speech bubbles on the top-right corner glow with electric cyan and white luminescence. Full-body robot character standing proudly, soft neon ambient rim light, isolated on neutral dark-grey studio background with soft contact shadow.`
  },
  {
    filename: "blip_11_sleep_timer.png",
    name: "Blip - Sleep Timer Mode",
    category: "App State: Sleep",
    desc: "Blip wearing a cozy nightcap, with gentle 'Zzz' floating from the chat bubble and the screen dimmed to a calm sleep curve.",
    prompt: `A cute mascot character for TMPlayer called Blip in sleep mode: the warm-cream TV robot wears a cozy striped fleece nightcap with a soft pom-pom tilted on his head. His dark CRT screen shows gentle closed sleeping curved eyes in soft cyan glow. Two soft 3D 'Zzz' letters float out from the cyan chat bubble on his head. He is curled up cozy on a pillow. Full-body character, ${STYLE_BASE}`
  },
  {
    filename: "blip_12_gliding_drone.png",
    name: "Blip - Turbo Drone (Seeking)",
    category: "App State: Playback",
    desc: "Blip floating effortlessly in mid-air with gentle cyan thruster rings under his feet and chat bubbles trailing like aerodynamic speed wings.",
    prompt: `A cute mascot character for TMPlayer called Blip in high-speed cloud streaming mode: the warm-cream TV robot is hovering in mid-air with soft glowing cyan energy rings under his rounded feet. His arms are stretched out like an airplane as he zooms forward smoothly. The cyan and white 3D chat bubbles trail behind his head with subtle speed motion. Full-body character, ${STYLE_BASE}`
  }
];

async function generateSingle(task) {
  const filePath = path.join(outDir, task.filename);
  const relPath = path.posix.join('blip_variations', task.filename);
  if (fs.existsSync(filePath) && fs.statSync(filePath).size > 1000) {
    console.log(`[EXISTS] Skipping ${task.filename}`);
    return { ...task, path: relPath, status: "cached" };
  }

  console.log(`[GENERATING] ${task.filename}...`);
  const url = `https://generativelanguage.googleapis.com/v1beta/models/gemini-nano-banana-3:generateContent?key=${apiKey}`;

  const body = {
    contents: [
      {
        parts: [{ text: task.prompt }]
      }
    ]
  };

  try {
    const res = await fetch(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(body)
    });

    if (!res.ok) {
      const errText = await res.text();
      console.error(`[ERROR] HTTP ${res.status} for ${task.filename}:`, errText);
      return { ...task, status: "failed", error: errText };
    }

    const data = await res.json();
    const part = data?.candidates?.[0]?.content?.parts?.[0];
    if (!part?.inlineData?.data) {
      console.error(`[ERROR] No image data returned for ${task.filename}`);
      return { ...task, status: "failed", error: "No image in response" };
    }

    const buffer = Buffer.from(part.inlineData.data, 'base64');
    fs.writeFileSync(filePath, buffer);
    console.log(`[SUCCESS] Saved ${task.filename} (${Math.round(buffer.length / 1024)} KB)`);
    return { ...task, path: relPath, status: "success" };
  } catch (err) {
    console.error(`[EXCEPTION] ${task.filename}:`, err.message);
    return { ...task, status: "failed", error: err.message };
  }
}

async function runAll() {
  console.log(`Starting generation of ${BLIP_VARIATIONS.length} Blip variations based on user reference...`);
  const results = [];
  const chunkSize = 2;
  for (let i = 0; i < BLIP_VARIATIONS.length; i += chunkSize) {
    const chunk = BLIP_VARIATIONS.slice(i, i + chunkSize);
    const chunkResults = await Promise.all(chunk.map(task => generateSingle(task)));
    results.push(...chunkResults);
    if (i + chunkSize < BLIP_VARIATIONS.length) {
      await new Promise(r => setTimeout(r, 1200));
    }
  }

  const manifestPath = path.join(mascotDir, 'blip_manifest.json');
  fs.writeFileSync(manifestPath, JSON.stringify({
    generatedAt: new Date().toISOString(),
    character: "Blip the TV Bot (Chat Bubble Edition)",
    referenceImageInspiration: "Warm-cream CRT TV with glossy black screen, white play triangle, and cyan/white chat bubbles",
    variations: results
  }, null, 2));

  console.log(`\nAll Blip variations generated! Manifest saved to ${manifestPath}`);
}

runAll();
