#!/usr/bin/env bash
# Pull Search Console data (read-only) into seo-data/api-<date>/ as JSON.
# Needs: gcloud application-default login, curl, jq. No secrets stored here.
# Usage: GSC_PROJECT=<gcp project id> scripts/seo/gsc-pull.sh [outdir]   (optional env: GSC_SITE, GSC_SITEMAP_URL, INSPECT_CAP)
set -euo pipefail

PROJECT="${GSC_PROJECT:?set GSC_PROJECT}"
SITE="${GSC_SITE:-sc-domain:tmplayer.org}"
ROOT="$(git rev-parse --show-toplevel)"
SITEMAP_URL="${GSC_SITEMAP_URL:-https://tmplayer.org/sitemap.xml}"
CAP="${INSPECT_CAP:-100}"
TODAY="$(date +%F)"
OUT="${1:-$ROOT/seo-data/api-$TODAY}"
ENC_SITE="$(jq -rn --arg s "$SITE" '$s|@uri')"
BASE="https://www.googleapis.com/webmasters/v3/sites/$ENC_SITE"
mkdir -p "$OUT"

TOKEN="$(gcloud auth application-default print-access-token)"
call() { # method url [json body]
  curl -sS --fail-with-body -X "$1" "$2" \
    -H "Authorization: Bearer $TOKEN" -H "X-Goog-User-Project: $PROJECT" \
    -H "Content-Type: application/json" ${3:+-d "$3"}
}

# GSC data lags about 2 days.
END="$(date -d '2 days ago' +%F)"
D28="$(date -d '29 days ago' +%F)"
M3="$(date -d '93 days ago' +%F)"

# query_all name start end dimensions-json [extra-json-object]
query_all() {
  local name="$1" start="$2" end="$3" dims="$4" extra="${5:-{\}}" row=0 file="$OUT/$1.json" tmp
  tmp="$(mktemp)"; echo '[]' > "$tmp"
  while :; do
    local body resp n
    body="$(jq -nc --arg s "$start" --arg e "$end" --argjson d "$dims" --argjson x "$extra" --argjson r "$row" \
      '{startDate:$s,endDate:$e,dimensions:$d,rowLimit:25000,startRow:$r,dataState:"final"} + $x')"
    resp="$(call POST "$BASE/searchAnalytics/query" "$body")" || { echo "FAIL $name: $resp" >&2; break; }
    n="$(jq '.rows // [] | length' <<<"$resp")"
    jq -c --slurpfile r <(jq '.rows // []' <<<"$resp") '. + $r[0]' "$tmp" > "$tmp.n" && mv "$tmp.n" "$tmp"
    row=$((row + n)); [ "$n" -lt 25000 ] && break
  done
  jq -n --arg s "$start" --arg e "$end" --argjson d "$dims" --slurpfile r "$tmp" \
    '{startDate:$s,endDate:$e,dimensions:$d,rows:$r[0]}' > "$file"
  rm -f "$tmp"; echo "$name: $(jq '.rows|length' "$file") rows"
}

for span in 28d:$D28 3m:$M3; do
  tag="${span%%:*}"; start="${span#*:}"
  query_all "query-$tag"      "$start" "$END" '["query"]'
  query_all "page-$tag"       "$start" "$END" '["page"]'
  query_all "query-page-$tag" "$start" "$END" '["query","page"]'
  query_all "country-$tag"    "$start" "$END" '["country"]'
  query_all "device-$tag"     "$start" "$END" '["device"]'
  query_all "date-$tag"       "$start" "$END" '["date"]'
  query_all "appearance-$tag" "$start" "$END" '["searchAppearance"]'
done

call GET "$BASE/sitemaps" > "$OUT/sitemaps.json" || true

# URL Inspection: top 30 pages by impressions (3 months) plus indexed-sitemap URLs with 0 impressions.
{
  jq -r '.rows | sort_by(-.impressions) | .[:30][] | .keys[0]' "$OUT/page-3m.json"
  curl -sS "$SITEMAP_URL" | grep -oE '<loc>[^<]+' | sed 's/<loc>//' | sort -u \
    | while read -r u; do jq -e --arg u "$u" '.rows|any(.keys[0]==$u)' "$OUT/page-3m.json" >/dev/null || echo "$u"; done
} | awk '!s[$0]++' | head -n "$CAP" > "$OUT/inspect-urls.txt"

: > "$OUT/inspection.ndjson"
while read -r u; do
  body="$(jq -nc --arg u "$u" --arg s "$SITE" '{inspectionUrl:$u,siteUrl:$s}')"
  r="$(curl -sS -X POST "https://searchconsole.googleapis.com/v1/urlInspection/index:inspect" \
    -H "Authorization: Bearer $TOKEN" -H "X-Goog-User-Project: $PROJECT" -H "Content-Type: application/json" -d "$body")" || r='{}'
  jq -c --arg u "$u" '{url:$u} + .' <<<"$r" >> "$OUT/inspection.ndjson" || true
done < "$OUT/inspect-urls.txt"
jq -s '.' "$OUT/inspection.ndjson" > "$OUT/inspection.json" && rm "$OUT/inspection.ndjson"
echo "inspection: $(jq length "$OUT/inspection.json") urls"
echo "done: $OUT"
