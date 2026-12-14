-- Cloudflare D1 schema for TMPlayer's global Workers AI filename resolution cache (/tmdb/resolve).
-- Setup:
--   npx wrangler d1 create tmplayer-resolve-cache
--   npx wrangler d1 execute tmplayer-resolve-cache --remote --file=webapp/tmdb/schema.sql
-- Bind on Cloudflare Pages project `tmplayer-webapp` as D1 binding `RESOLVE_DB` (alongside Workers AI binding `AI`).
-- Note: webapp/tmdb/resolve.ts also runs `CREATE TABLE IF NOT EXISTS` once per isolate so a fresh D1 binding works immediately.

CREATE TABLE IF NOT EXISTS resolve_cache (
    sig TEXT PRIMARY KEY,
    matcher_v INTEGER NOT NULL,
    json TEXT NOT NULL,
    expires_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_resolve_cache_expires ON resolve_cache (expires_at);
