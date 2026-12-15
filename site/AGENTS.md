# Working on tmplayer.org

The rules for changing the site, on top of the repository's [AGENTS.md](../AGENTS.md). How to run
it, add a page, a string or a language, and how to measure it, is in [README.md](README.md); this
file holds what must stay true. Every rule exists so a new page or a release reaches search
engines the same way the existing ones do.

After any change: `pnpm -C site build`, `python3 scripts/site-i18n-check.py` and
`python3 scripts/site-links.py` (CI runs all three).

## Topic files (read when the task touches them)

- [docs/agents/site-seo.md](../docs/agents/site-seo.md): adding or changing a page, head tags, strings, sitemap, releases, caching, crawler files, site screenshots and social cards, the home stats.
- [docs/agents/site-sponsoring.md](../docs/agents/site-sponsoring.md): anything about the support ask, sponsor sheet, Buy Me a Coffee, the support page.
- [docs/agents/site-infra.md](../docs/agents/site-infra.md): vercel.json CSP, the inline script hashes, the download mirror worker, performance (layout shift, Lighthouse).
