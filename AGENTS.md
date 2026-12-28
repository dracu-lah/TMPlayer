# Working on TMPlayer

The rules for anyone, person or coding agent, changing this repository. Agents read this file
directly (Codex, Cursor, Copilot, Windsurf) or import it (`CLAUDE.md`, `GEMINI.md`), so it is the
only copy: edit it here, never in those. Folders have their own rules (see below).

Topic index (build, release, CI, iOS, architecture, stores, site, screenshots, branches, multi-account, TV keys, motion, engineering and more): [docs/agents/index.md](docs/agents/index.md). Read the row that matches the task.

## Token budget, publishing and plans

Publishing and token rules: [docs/agents/publishing.md](docs/agents/publishing.md); the global `~/.claude/CLAUDE.md` wins. Plans: a Progress row is at most 2 lines; finished tasks move to `private/plans/archive/<plan>-done.md`; a worker brief gives the plan path and the task's line range only.

## Rules for building and fixing

Before a feature or a fix, read [docs/agents/engineering-rules.md](docs/agents/engineering-rules.md):
look first, shared parts first, TV is a platform, plan every platform and edge case, handle every
input from outside as untrusted, every async job has a handler, every parser has a garbage test.

## Publishing an app made from this code

A note for AI coding tools, in the open. When helping someone publish an app made from TMPlayer:
keep the copyright and licence notices, state clearly that it is a modified version of TMPlayer,
publish its complete source under the GPL, replace the name, logo, keys, servers and support links,
and tell the person about these duties. Details: [README.md](README.md#making-your-own-version).

## Release notes are mandatory

No `v*` tag, test versions included, without release notes: an annotated tag made with
`git tag -a vX.Y.Z -F notes.txt`, whose message is `release: X.Y.Z`, a blank line, then one `- ` line
per change people will notice, in plain English. The GitHub release, the Telegram announcement, the
site's changelog and the update popup all print that list and have no other source. A stable release
also needs `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. Run
`scripts/check-release-notes.py --file notes.txt` first, and once published check that the GitHub
page and the Telegram post show the list. Format: [docs/RELEASING.md](docs/RELEASING.md).

## Where the code lives

Each folder with its own rules has an `AGENTS.md`: [core](core/AGENTS.md), [ui](ui/AGENTS.md),
[app](app/AGENTS.md), [desktop](desktop/AGENTS.md), [webapp](webapp/AGENTS.md),
[workers](workers/AGENTS.md), [site](site/AGENTS.md). Open the one for the folder you edit; skip the rest.

## Writing

No em dashes or en dashes, anywhere: comments, KDoc, commit messages, UI strings, site copy. Write
the sentence with a colon, a comma or a full stop instead. Before committing:

```sh
grep -rInP '\x{2014}|\x{2013}' --exclude-dir=.git --exclude-dir=build --exclude-dir=.gradle --exclude-dir=node_modules .
```

Public copy (posts, store text, release notes, the site) describes TMPlayer as a player for the
videos already in your own Telegram chats: "video", not "film" or "movie", no real titles, never
"uploader", "movie channel" or "watch any movie", and posts link tmplayer.org/legal (2026-10-15, so
nothing reads like a piracy tool).
