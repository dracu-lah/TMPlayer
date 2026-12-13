import fs from 'node:fs';
import path from 'node:path';

const apiKey = process.env.GEMINI_API_KEY || process.env.GOOGLE_AI_API_KEY;
if (!apiKey) {
  console.error("Error: GEMINI_API_KEY is not set in environment.");
  process.exit(1);
}

const mascotDir = path.resolve(import.meta.dirname, '..');
const outDir = path.join(mascotDir, 'generated');
fs.mkdirSync(outDir, { recursive: true });

export const MASCOT_CHARACTERS = [
  {
    id: "teleo_lynx",
    name: "Teleo the Messenger Lynx",
    species: "Nordic Lynx / Cyber-Cat",
    personality: "Savvy, quick-witted, agile navigator of Telegram channels and cloud streams.",
    concept: "Fluffy blue-grey lynx with signature folded paper-airplane ear tufts (nodding to Telegram), stylish round tortoiseshell spectacles, and a sleek matte-black TV remote with a glowing cyan scrubber bar.",
    signatureProp: "Matte black TV remote with glowing cyan play button and scrubber track.",
    uiPlacement: "Home page hero, video player controls tour, desktop app status."
  },
  {
    id: "zephyr_lemur",
    name: "Zephyr the Sky Lemur",
    species: "Ring-tailed Lemur (Direct Stremur-Class Mascot)",
    personality: "Curious, charming, mischievous movie-buff with boundless enthusiasm.",
    concept: "Plump, cuddly cerulean-blue lemur with soft fuzzy tactile fur, round glasses, expressive golden eyes, and a long fluffy striped tail curled playfully around a TV remote.",
    signatureProp: "Long striped tail holding gadgets, snacks, or remote.",
    uiPlacement: "Website mascot, Get Started onboarding, empty library state."
  },
  {
    id: "blip_bot",
    name: "Blip the TV Bot",
    species: "Retro-Futuristic Companion Robot",
    personality: "Loyal, friendly, ultra-reliable buffer-free companion.",
    concept: "Chubby rounded blue retro robot with a dark CRT monitor face showing glowing cyan emotive play-arrow eyes, cute antenna with glowing amber tip, and tactile rubber limbs.",
    signatureProp: "CRT screen face that displays video status and playback icons.",
    uiPlacement: "Android TV 10-foot UI, updater notifications, codec settings."
  },
  {
    id: "pip_glider",
    name: "Pip the Cloud Glider",
    species: "Sugar Glider / Flying Squirrel",
    personality: "Hyper-fast, airborne streamer who glides across high-bitrate video streams.",
    concept: "Miniature adorable sugar glider with oversized glossy dark eyes, soft periwinkle fur, cyan wing flaps, gliding with a micro TV remote held in its paws.",
    signatureProp: "Cyan aerodynamic gliding wings.",
    uiPlacement: "Download mirror page, fast-forward / seeking indicator, mobile app."
  },
  {
    id: "ollie_otter",
    name: "Ollie the Cloud Otter",
    species: "River / Sea Otter",
    personality: "Relaxed, playful, content stream-surfer who loves cozy movie nights.",
    concept: "Chubby blue-slate otter floating happily on a velvet couch cushion, balancing a bowl of popcorn on its belly while holding a remote control.",
    signatureProp: "Popcorn bowl and plush sofa cushion.",
    uiPlacement: "Watch history empty state, favorites tab, TV couch mode."
  },
  {
    id: "lumi_fox",
    name: "Lumi the Radar Fox",
    species: "Fennec Fox",
    personality: "Attentive listener, discovers hidden gem videos and indie channels.",
    concept: "Fennec fox with giant radar ears picking up broadcast signals, glowing cyan tail tip, wearing sleek wireless studio monitor headphones.",
    signatureProp: "Oversized radar ears and glowing studio headphones.",
    uiPlacement: "Search & discover bar, audio track selector, equalizer."
  },
  {
    id: "barnaby_bear",
    name: "Barnaby the Cinephile Bear",
    species: "Plush Blue Bear / Red Panda Hybrid",
    personality: "Warm, fatherly, loves classic cinema and 4K remasters.",
    concept: "Portly, huggable navy-blue bear in an oversized cream-and-gold cable-knit sweater, wearing small wire reading spectacles and clutching a golden cinema ticket.",
    signatureProp: "Golden cinema play ticket and knitted sweater.",
    uiPlacement: "Sponsor / Support sheet, About page, community credits."
  },
  {
    id: "milo_raccoon",
    name: "Milo the Codec Scout",
    species: "Bandit Raccoon",
    personality: "Clever hacker, plays any file format: MKV, AV1, HEVC without breaking a sweat.",
    concept: "Blue-furred raccoon with dark bandit eye-mask, flip-up technician goggles, carrying a glowing film reel and a tiny brass wrench.",
    signatureProp: "Technician goggles and glowing video film reel.",
    uiPlacement: "Troubleshooting page, error screens ('Can't decode? Milo is on it!')."
  },
  {
    id: "kip_sloth",
    name: "Kip the Couch Connoisseur",
    species: "Three-Toed Sloth",
    personality: "Unapologetic binge-watcher; proves TMPlayer requires zero effort.",
    concept: "Adorable smiling blue sloth draped lazily over a modern armchair, wearing fuzzy slippers and lazily pointing a remote at the viewer.",
    signatureProp: "Cozy blanket and fuzzy slippers.",
    uiPlacement: "Sleep timer, resume playback dialog, Sunday binge badge."
  },
  {
    id: "puff_creature",
    name: "Puff the Stream Sprite",
    species: "Bioluminescent Cloud Sprite",
    personality: "Lightweight, ethereal, floats like a cloud without consuming RAM.",
    concept: "Translucent buoyant glowing creature with gentle cyan bioluminescence, floating smoothly like a cloud with cute floating paws holding a holographic play token.",
    signatureProp: "Holographic glowing cyan play token.",
    uiPlacement: "Lightweight web player, PWA installer, memory saver mode."
  },
  {
    id: "echo_bat",
    name: "Echo the Night Bat",
    species: "Micro Fruit Bat",
    personality: "Nocturnal cinema fanatic, perfect for late-night viewing sessions.",
    concept: "Ultra-cute tiny fruit bat with velvety blue wings wrapped snug like a fleece blanket, hanging upside down with wide sparkling eyes watching a glowing screen.",
    signatureProp: "Velvet wing blanket and glowing cyan ear tips.",
    uiPlacement: "Dark theme toggle, night mode, ambient backlight controls."
  },
  {
    id: "cosmo_hamster",
    name: "Cosmo the Astro-Player",
    species: "Space Hamster",
    personality: "Energetic explorer traveling through deep media galaxies.",
    concept: "Tiny fearless blue hamster in a futuristic bubble helmet and space suit with a glowing cyan chest display, holding a miniature navigation joystick.",
    signatureProp: "Bubble astronaut helmet with cyan glow.",
    uiPlacement: "Release updates, changelog, new feature announcements."
  }
];

export const DESIGN_SYSTEMS = [
  {
    id: "style_3d_fluffy",
    name: "3D Tactile Fluffy (Pixar / Stremur Style)",
    description: "Volumetric 3D digital illustration with micro-fiber fur, painterly rim lighting, soft subsurface scattering, and tactile props. Friendly, cuddly, premium.",
    promptSuffix: "Style: high-end 3D character illustration in the aesthetic of modern animated feature films and Stremio mascot Stremur. Soft tactile micro-fiber fur with painterly brush highlights, volumetric lighting, gentle rim light, warm subsurface scattering. Clean isolated studio background, soft contact shadow directly underneath, three-quarter view, expressive friendly facial details. No text, no watermark, professional character design."
  },
  {
    id: "style_2d_vector",
    name: "2D Modern Editorial Tech Vector (Duolingo / Linear Style)",
    description: "Clean vector mascot with bold geometric silhouettes, flat color blocking with crisp tonal accents, clean line weight, SVG-friendly and UI ready.",
    promptSuffix: "Style: modern premium 2D vector character illustration, flat tech editorial aesthetic like Duolingo or Linear app mascot. Crisp geometric vector silhouettes, bold clean outlines, rich flat color fills in cyan, navy and white with subtle minimal cel-shading. Flat solid background, isolated character pose. Clean, scalable, modern app UI art. No text, no watermark."
  },
  {
    id: "style_3d_clay",
    name: "3D Glossy Claymorphism (TMPlayer Social Style)",
    description: "Smooth satin clay and toy plastic finish, chunky rounded bevels, soft ambient occlusion, fingerprint-free sheen. Matches TMPlayer's existing promotional card standard.",
    promptSuffix: "Style: soft glossy 3D clay toy render, premium app 3D icon illustration. Smooth satin plastic and clay material with gentle sheen, chunky rounded beveled shapes, smooth tactile surface, soft key light from top-left, soft blurred contact shadow underneath. Clean solid white studio background. No text, no watermark, refined 3D claymorphic finish."
  },
  {
    id: "style_storybook",
    name: "2.5D Storybook Painterly (Cozy Indie Game Style)",
    description: "Warm textured gouache and watercolor brushwork, pencil contour lines, inviting handcrafted aesthetic, full of story and charm.",
    promptSuffix: "Style: cozy storybook digital painting, warm gouache and watercolor textures, soft pencil outlines, gentle painterly brushstrokes, whimsical indie game character art. Warm natural lighting, soft textured paper grain background. Delightful and inviting. No text, no watermark."
  }
];

// List of image tasks to generate
export const GENERATION_TASKS = [
  // 1. All 12 characters in Style A (3D Tactile Fluffy - Stremur competitor)
  {
    filename: "char_01_teleo_lynx_3d.png",
    characterId: "teleo_lynx",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Teleo the Lynx: a cute, friendly anthropomorphic cerulean-blue lynx with distinct paper-airplane-folded ear tufts, large expressive warm amber eyes, and stylish round tortoiseshell spectacles perched low on his muzzle. He is sitting comfortably holding a sleek matte-black TV remote control with a glowing cyan play button and scrubber line. Style: high-end 3D character illustration like Stremio mascot Stremur, soft fluffy micro-fiber fur with painterly highlights, volumetric lighting, gentle rim light, clean isolated white studio background with soft contact shadow underneath."
  },
  {
    filename: "char_02_zephyr_lemur_3d.png",
    characterId: "zephyr_lemur",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Zephyr the Lemur (similar in spirit to Stremio's Stremur): a plump, cuddly electric-blue lemur with soft fuzzy fluffy fur, round wire glasses, playful smirk, and a long fluffy blue-and-cyan striped tail curled upward holding a black TV remote with a cyan play symbol. Volumetric 3D digital illustration, painterly fur texture, soft rim lighting, warm studio illumination, isolated on white background with gentle contact shadow underneath. No text, no watermark."
  },
  {
    filename: "char_03_blip_bot_3d.png",
    characterId: "blip_bot",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Blip: an ultra-cute chubby blue retro-futuristic mini companion robot. Its head is a friendly rounded CRT television monitor with a dark glass screen displaying glowing cyan emotive play-triangle eyes and an animated smile. It has a little bendy antenna with an amber light tip, smooth satin sky-blue casing, and cute rounded hands holding a TV remote. Volumetric 3D render, Pixar toy style, soft studio lighting, isolated on white background."
  },
  {
    filename: "char_04_pip_glider_3d.png",
    characterId: "pip_glider",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Pip: an adorable, fluffy periwinkle-blue sugar glider flying squirrel with large glossy dark eyes, tiny pink nose, and cyan-edged gliding membranes spread out as if floating through the air. He wears small aviator goggles on his forehead and clutches a sleek mini TV remote. Fluffy 3D digital illustration, micro-fiber fur, volumetric studio lighting, isolated on clean white background."
  },
  {
    filename: "char_05_ollie_otter_3d.png",
    characterId: "ollie_otter",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Ollie: a chubby, lovable cerulean-blue river otter lying comfortably on his back on a fluffy navy-blue couch cushion. He has a soft cream belly, whiskers, and is happily balancing a striped bucket of popcorn on his tummy while holding a TV remote with his paws. Stylized 3D character art, soft velvety fur, warm cinematic rim lighting, isolated on white background with contact shadow."
  },
  {
    filename: "char_06_lumi_fox_3d.png",
    characterId: "lumi_fox",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Lumi: a charismatic fennec fox with oversized radar ears with cyan inner tufts, sparkling turquoise eyes, and a bushy tail with a soft glowing cyan tip. He is wearing sleek wireless white-and-cyan DJ streaming headphones around his neck and pointing a slim black TV remote. Fluffy 3D digital illustration, tactile fur, studio key light, isolated on white background."
  },
  {
    filename: "char_07_barnaby_bear_3d.png",
    characterId: "barnaby_bear",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Barnaby: a portly, friendly navy-blue bear with red-panda facial markings, wearing small round wire reading glasses and a cozy cream-and-gold cable-knit sweater. He is sitting holding a golden cinema admission ticket with an embossed play icon and a TV remote. High quality 3D character illustration, warm tactile sweater wool and soft fur, isolated on white background."
  },
  {
    filename: "char_08_milo_raccoon_3d.png",
    characterId: "milo_raccoon",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Milo: a smart, clever blue-grey raccoon with a dark bandit face mask, bright curious eyes, wearing flip-up brass technician goggles. He is inspecting a glowing cyan video film reel with one paw while holding a TV remote in the other. Fluffy 3D digital character art, painterly lighting, isolated on clean white background."
  },
  {
    filename: "char_09_kip_sloth_3d.png",
    characterId: "kip_sloth",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Kip: a sweet, smiling blue sloth lounging completely relaxed over a comfortable armchair. He has shaggy soft blue fur, sleepy happy eyes, wearing cozy fleece slippers, and lazily holding a TV remote pointed forward. High-end 3D character render, tactile shaggy fur, soft lighting, isolated on white background."
  },
  {
    filename: "char_10_puff_creature_3d.png",
    characterId: "puff_creature",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Puff: a translucent, bouncy glowing cloud creature in shades of sky blue and cyan, with tiny floating wings, cheerful round anime eyes, and little floating paws holding a glowing cyan play button orb. Glossy translucent 3D render with inner bioluminescent glow, isolated on clean white background."
  },
  {
    filename: "char_11_echo_bat_3d.png",
    characterId: "echo_bat",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Echo: an ultra-cute miniature fruit bat with soft velvety navy-blue fur, big sparkling curious eyes, and rounded ears with glowing cyan radar rings. His velvety wings are wrapped snugly around his body like a cozy fleece blanket as he watches a TV remote. High quality 3D character art, soft lighting, isolated on white background."
  },
  {
    filename: "char_12_cosmo_hamster_3d.png",
    characterId: "cosmo_hamster",
    styleId: "style_3d_fluffy",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer called Cosmo: a tiny, energetic blue hamster wearing a clear bubble astronaut helmet and a cute white-and-cyan streaming flight suit with a play icon badge on the chest. He is holding a tiny video remote like a spaceship flight stick. Volumetric 3D toy character render, glossy helmet reflection, isolated on clean white background."
  },

  // 2. Style Variations for Leading Contenders (Zephyr, Teleo, Blip)
  // Style B: 2D Flat Tech Vector
  {
    filename: "char_02_zephyr_2d_vector.png",
    characterId: "zephyr_lemur",
    styleId: "style_2d_vector",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Zephyr the blue lemur wearing glasses and holding a TV remote with a cyan play button. Style: premium modern 2D vector character illustration, flat tech editorial style like Duolingo or Linear. Clean geometric shapes, bold crisp outlines, rich flat color blocking in cerulean blue, cyan and navy. Isolated on clean white background. Scalable app UI illustration."
  },
  {
    filename: "char_01_teleo_2d_vector.png",
    characterId: "teleo_lynx",
    styleId: "style_2d_vector",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Teleo the blue lynx with paper-airplane ear tufts, round glasses, and a TV remote. Style: clean modern 2D flat vector character illustration, tech editorial aesthetic, bold silhouettes, flat colors with sharp minimal shadows, isolated on white background."
  },
  {
    filename: "char_03_blip_2d_vector.png",
    characterId: "blip_bot",
    styleId: "style_2d_vector",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Blip the chubby blue TV robot with a CRT screen face displaying glowing cyan play eyes, waving one hand and holding a remote. Style: modern 2D vector app mascot, clean geometric curves, flat colors in cyan, dark slate and white, isolated on white background."
  },

  // Style C: 3D Glossy Claymorphism (TMPlayer Social Style)
  {
    filename: "char_02_zephyr_3d_clay.png",
    characterId: "zephyr_lemur",
    styleId: "style_3d_clay",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Zephyr the blue lemur with round spectacles and a long striped tail holding a TV remote. Style: soft glossy 3D toy clay render, smooth satin plastic and clay material with gentle sheen, chunky rounded beveled forms, smooth fingerprint-free surface, soft key light from top-left, soft blurred contact shadow underneath, isolated on solid white background."
  },
  {
    filename: "char_01_teleo_3d_clay.png",
    characterId: "teleo_lynx",
    styleId: "style_3d_clay",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Teleo the blue lynx with paper-airplane ear tufts and spectacles, holding a TV remote. Style: soft glossy 3D clay toy render, chunky rounded shapes, smooth satin clay material with gentle sheen, soft contact shadow underneath, clean white studio background."
  },
  {
    filename: "char_03_blip_3d_clay.png",
    characterId: "blip_bot",
    styleId: "style_3d_clay",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Blip the round blue robot with a TV screen face displaying a glowing play icon. Style: smooth glossy 3D clay and plastic toy render, chunky bevels, satin finish, soft contact shadow, isolated on clean white background."
  },

  // Style D: 2.5D Storybook Painterly
  {
    filename: "char_02_zephyr_storybook.png",
    characterId: "zephyr_lemur",
    styleId: "style_storybook",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Zephyr the cute blue lemur wearing glasses and holding a TV remote. Style: cozy storybook digital painting, textured gouache and watercolor brushes, delicate pencil outlines, gentle whimsical feel, soft textured paper background."
  },
  {
    filename: "char_01_teleo_storybook.png",
    characterId: "teleo_lynx",
    styleId: "style_storybook",
    role: "couch_streamer",
    prompt: "An original mascot character for TMPlayer: Teleo the blue lynx with paper-airplane ear tufts, glasses, and a TV remote. Style: charming storybook gouache painting, watercolor texture, pencil contours, warm cozy artistic aesthetic."
  },

  // 3. Contextual Roles (Matching Stremio's Knight, Scientist, Guide, Couch)
  {
    filename: "role_knight_zephyr.png",
    characterId: "zephyr_lemur",
    styleId: "style_3d_fluffy",
    role: "guardian_shield",
    prompt: "An original mascot character for TMPlayer: Zephyr the blue lemur dressed as a noble streaming knight (like Stremio's Knight Stremur). He wears a shiny medieval chainmail hood, holds a golden knight helmet under one arm, and proudly holds a polished golden medieval shield embossed with the glowing TMPlayer play-and-scrubber logo. Fluffy 3D digital character art, volumetric lighting, isolated on white background."
  },
  {
    filename: "role_scientist_zephyr.png",
    characterId: "zephyr_lemur",
    styleId: "style_3d_fluffy",
    role: "tech_scientist",
    prompt: "An original mascot character for TMPlayer: Zephyr the blue lemur as a mad video-codec scientist (like Stremio's Scientist Stremur). He wears a white lab coat with a purple tie, flip-up welding goggles with glowing neon green lenses, holding a TV remote sparking with electric energy in one hand, while his long striped tail holds a glass flask of glowing magenta bubbling liquid. Fluffy 3D character render, isolated on white background."
  },
  {
    filename: "role_guide_zephyr.png",
    characterId: "zephyr_lemur",
    styleId: "style_3d_fluffy",
    role: "guide_onboarding",
    prompt: "An original mascot character for TMPlayer: Zephyr the blue lemur as an enthusiastic welcoming guide. He wears a stylish cyan scout vest and round glasses, standing joyfully and waving with both paws, pointing towards a floating holographic welcome sign with a play icon. 3D character illustration, warm friendly lighting, isolated on white background."
  },
  {
    filename: "role_knight_teleo.png",
    characterId: "teleo_lynx",
    styleId: "style_3d_fluffy",
    role: "guardian_shield",
    prompt: "An original mascot character for TMPlayer: Teleo the blue lynx with paper-airplane ear tufts dressed as a guardian knight. He wears chainmail armor, holds a knight helmet with a purple feather plume, and stands behind a polished golden heraldic shield emblazoned with a glowing cyan play button. High quality 3D digital illustration, isolated on white background."
  },
  {
    filename: "role_scientist_blip.png",
    characterId: "blip_bot",
    styleId: "style_3d_fluffy",
    role: "tech_scientist",
    prompt: "An original mascot character for TMPlayer: Blip the blue TV robot dressed as a mad scientist. It wears a miniature white lab coat, has sparks of harmless electricity crackling from its antenna, its CRT screen face displays swirling science equations and a play icon, and it holds a test tube of glowing liquid. Volumetric 3D character render, isolated on white background."
  }
];

async function generateSingle(task, model = "gemini-nano-banana-3") {
  const filePath = path.join(outDir, task.filename);
  const relPath = path.posix.join('generated', task.filename);
  if (fs.existsSync(filePath) && fs.statSync(filePath).size > 1000) {
    console.log(`[EXISTS] Skipping ${task.filename}`);
    return { ...task, path: relPath, status: "cached" };
  }

  console.log(`[GENERATING] ${task.filename}...`);
  const url = `https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent?key=${apiKey}`;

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
  console.log(`Starting generation of ${GENERATION_TASKS.length} mascot variations...`);
  const results = [];

  // Run in chunks of 2 to balance speed and rate limits
  const chunkSize = 2;
  for (let i = 0; i < GENERATION_TASKS.length; i += chunkSize) {
    const chunk = GENERATION_TASKS.slice(i, i + chunkSize);
    const chunkResults = await Promise.all(chunk.map(task => generateSingle(task)));
    results.push(...chunkResults);
    // 1-second breather between chunks
    if (i + chunkSize < GENERATION_TASKS.length) {
      await new Promise(r => setTimeout(r, 1200));
    }
  }

  // Save manifest
  const manifestPath = path.join(mascotDir, 'manifest.json');
  fs.writeFileSync(manifestPath, JSON.stringify({
    generatedAt: new Date().toISOString(),
    characters: MASCOT_CHARACTERS,
    designSystems: DESIGN_SYSTEMS,
    images: results
  }, null, 2));

  console.log(`\nAll done! Manifest written to ${manifestPath}`);
}

runAll();
