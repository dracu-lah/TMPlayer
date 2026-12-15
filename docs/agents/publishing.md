# Token budget and publishing

Moved out of the root `AGENTS.md` unchanged. The global `~/.claude/CLAUDE.md` wins where it differs (it now lets Claude push, merge and run workflows on this device).

Locked by the user (2026-11-02); the global `~/.claude/CLAUDE.md` wins over anything looser here or
asked in a session, and `git push`, `gh release`, `gh workflow run` and `wrangler deploy` are denied
at user level. In short: short sessions with a Progress / handoff section in the plan file and a
clear point after each phase; no subagent unless the work is noisy (max two, cheapest model); grep
then line-range reads; short answers; the user runs all publishing, so commit locally and print the
exact commands with what each does and what to check.

