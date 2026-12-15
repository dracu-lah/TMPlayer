#!/usr/bin/env bash
# SessionStart: tell Claude to triage new GitHub issues and reports in a parallel background agent.
# Quiet and fast: one gh call (4 s cap), no writes; prints nothing unless an issue was updated or a log file is new since the marker. The triage agent writes the marker when it is done.
cd "$(dirname "$0")/../.." || exit 0
if [[ -x scripts/purge-local-copies.sh ]]; then
  scripts/purge-local-copies.sh >/dev/null 2>&1 || true
fi
marker=private/.triage-last-check
since=$(cat "$marker" 2>/dev/null || echo "never")
if [ "$since" = "never" ]; then
  open=$(timeout 4 gh issue list --state open --limit 50 --json number,title,updatedAt --jq '.[]|"#\(.number) \(.title) (\(.updatedAt))"' 2>/dev/null)
else
  open=$(timeout 4 gh issue list --state open --limit 50 --json number,title,updatedAt --jq ".[]|select(.updatedAt>\"$since\")|\"#\(.number) \(.title) (\(.updatedAt))\"" 2>/dev/null)
fi
if [ "$since" = "never" ]; then logs=$(ls issues-logs 2>/dev/null | head -20)
else logs=$(find issues-logs -type f -newermt "$since" 2>/dev/null | head -20); fi
[ -z "$open" ] && [ -z "$logs" ] && exit 0 # nothing new (or gh unavailable): inject nothing, no tokens
ctx="ISSUE TRIAGE (project hook, standing user order 2026-12-05: do this without asking). At the start of this session, launch ONE background agent now, in parallel, before other work. Last check: $since. Updated open issues since then:
$open
New files in issues-logs/ since then:
${logs:-none}
The agent: read those issues and their comments (gh issue view N --comments), read the log files and any report codes (TMP-XXXX, NAME-XXXX) written in issues, comments or by the user (the inbox has no read route: give the user the exact wrangler r2 object get command, never run wrangler login), triage each into: real bug (cause, repro, platform), feature request, duplicate, needs info. Queue real bugs as tasks in private/plans/ with model, depends and files, and fix them with worker agents in git worktrees per the global rules (commit locally, never push or comment on GitHub unless the user asks). Finish by writing the time to private/.triage-last-check (date -u +%FT%TZ) and report one line per issue to the main session."
jq -n --arg c "$ctx" '{hookSpecificOutput:{hookEventName:"SessionStart",additionalContext:$c}}'
