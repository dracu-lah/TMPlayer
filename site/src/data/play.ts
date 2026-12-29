// The Google Play listing (org.tmplayer), a separate app from the GitHub APK (com.tmplayer).
// The one switch is "playListed": true in public/latest.json, the same one the GitHub app reads:
// add it once the listing is public, and the home band, the hero's choice, the popup, the download
// page's card, the FAQ entry and the JSON-LD link all appear with the next deploy. Until then a
// build shows none of it. TM_PLAY=1 turns it on for a local build.
import latest from '../../public/latest.json';

export const PLAY_LIVE = (latest as Record<string, unknown>).playListed === true;
export const PLAY_ON = PLAY_LIVE || process.env.TM_PLAY === '1';
export const PLAY_URL = 'https://play.google.com/store/apps/details?id=org.tmplayer';

// Google's own badge files, unmodified, with their clear space built in (646 by 250), from
// play.google.com/intl/en_us/badges/. There is no Ukrainian file, so it takes the English one.
const BADGES = ['en', 'de', 'fr', 'it', 'ja', 'ko', 'ru', 'pl', 'tr', 'vi', 'id', 'ar', 'fa', 'cs',
  'hi', 'bn', 'ml', 'es-419', 'pt-BR', 'zh-CN', 'zh-TW'];
export const playBadge = (tag: string) => `/badges/google-play/${BADGES.includes(tag) ? tag : 'en'}.png`;
