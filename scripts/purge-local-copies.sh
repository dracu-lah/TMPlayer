#!/usr/bin/env bash
# Purge gitignored local triage copies past the retention window promised on /privacy/:
#   - issues-logs/, issue-images/, and *digest*.md: older than 30 days
#   - private/sentry/: older than 90 days
# Never follows symlinks and never deletes git-tracked files.
set -euo pipefail

dry_run=0
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --dry-run)
      dry_run=1
      shift
      ;;
    --root)
      if [[ $# -lt 2 ]]; then
        echo "error: --root requires a directory argument" >&2
        exit 2
      fi
      root="$2"
      shift 2
      ;;
    -h | --help)
      echo "Usage: $0 [--dry-run] [--root <dir>]"
      exit 0
      ;;
    *)
      echo "error: unknown argument: $1" >&2
      exit 2
      ;;
  esac
done

in_git=0
if git -C "$root" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  in_git=1
fi

is_tracked() {
  local rel="$1"
  [[ $in_git -eq 1 ]] && git -C "$root" ls-files --error-unmatch -- "$rel" >/dev/null 2>&1
}

purge_file() {
  local file="$1"
  # Never follow or delete symlinks.
  [[ -L "$file" || ! -f "$file" ]] && return 0

  local rel="${file#"$root"/}"
  if is_tracked "$rel"; then
    return 0
  fi

  if [[ $dry_run -eq 1 ]]; then
    printf 'would delete: %s\n' "$rel"
  else
    rm -- "$file"
    printf 'deleted: %s\n' "$rel"
  fi
}

purge_dir() {
  local dir="$1"
  local days="$2"
  shift 2
  [[ -d "$dir" && ! -L "$dir" ]] || return 0

  while IFS= read -r -d '' f; do
    purge_file "$f"
  done < <(find -P "$dir" "$@" -type f -mtime "+$days" -print0 2>/dev/null)
}

purge_dir "$root/issues-logs" 30
purge_dir "$root/issue-images" 30
purge_dir "$root/private/sentry" 90
purge_dir "$root/private" 30 -maxdepth 2 -name '*digest*.md'
purge_dir "$root" 30 -maxdepth 1 -name '*digest*.md'
