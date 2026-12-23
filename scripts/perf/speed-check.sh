#!/usr/bin/env bash
# speed-check.sh SERIAL RESULTS BASELINE   measure the installed build, fail if slower than BASELINE
# speed-check.sh --save SERIAL RESULTS     measure and only write RESULTS, to be a baseline
#
# The phone's speed numbers before a tag: cold start, memory, frames at rest, Home scroll,
# carousel, tabs and the Chats list. Swipes and taps only: no install, no uninstall, no data
# cleared. It stops as soon as the app is not in front, and then writes no results.
# Both files are "metric value" lines, lower is better. Install with tv-install.sh first.
#
# Exit 0 no worse, 1 worse or the app crashed, 2 usage or unreadable input, 3 app not in front.
#
# ADB names the adb to use, PKG the package (com.tmplayer.test), RUNS the rounds per screen
# whose median counts (3), TOLERANCE the percent a number may grow (15), PAUSE scales every
# wait (1; the test uses 0).
set -euo pipefail

usage() {
	echo "usage: speed-check.sh SERIAL RESULTS BASELINE | speed-check.sh --save SERIAL RESULTS" >&2
	exit 2
}
die() {
	echo "speed-check: $*" >&2
	exit 2
}

save=
if [ "${1:-}" = --save ]; then
	save=1
	shift
	[ $# -eq 2 ] || usage
else
	[ $# -eq 3 ] || usage
fi
serial=$1
results=$2
baseline=${3:-}
[ -n "$save" ] || [ -s "$baseline" ] || die "no baseline at $baseline (make one with --save)"

adb=${ADB:-adb}
pkg=${PKG:-com.tmplayer.test}
runs=${RUNS:-3}
tolerance=${TOLERANCE:-15}
pause=${PAUSE:-1}
[[ $pkg =~ ^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$ ]] || die "bad package name: $pkg"
[[ $runs =~ ^[1-9][0-9]?$ ]] || die "bad RUNS: $runs"
[[ $tolerance =~ ^[0-9]{1,3}$ ]] || die "bad TOLERANCE: $tolerance"

a() { "$adb" -s "$serial" shell "$@" </dev/null | tr -d '\r'; }
nap() { [ "$pause" = 0 ] || sleep "$(awk -v s="$1" -v p="$pause" 'BEGIN { print s * p }')"; }

front() {
	local focus
	focus=$(a dumpsys window | grep mCurrentFocus || true)
	if ! grep -qF " $pkg/" <<<"$focus"; then
		echo "speed-check: $pkg is not in front, stopped" >&2
		exit 3
	fi
}

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

# note METRIC VALUE: one sample. A value that is not a number is a failed measurement, never a zero.
note() {
	[[ $2 =~ ^[0-9]+(\.[0-9]+)?$ ]] || die "could not read $1 from the device"
	echo "$2" >>"$work/$1"
}

median() {
	sort -n "$1" | awk '{ v[NR] = $1 } END { print NR % 2 ? v[(NR + 1) / 2] : (v[NR / 2] + v[NR / 2 + 1]) / 2 }'
}

crashes() {
	a logcat -d -s AndroidRuntime | grep -cF "Process: $pkg," || true
}

# Screen positions as fractions of the screen, measured on a 1080x2400 phone.
size=$(a wm size | awk -F': ' '/size:/ { v = $2 } END { print v }')
[[ $size =~ ^[0-9]+x[0-9]+$ ]] || die "cannot read the screen size"
width=${size%x*}
height=${size#*x}
px() { echo $((width * $1 / 1080)); }
py() { echo $((height * $1 / 2400)); }
swipe() {
	a input swipe "$(px "$1")" "$(py "$2")" "$(px "$3")" "$(py "$4")" "$5"
	front
}
tap() {
	a input tap "$(px "$1")" "$(py 2230)"
	front
}

reset() {
	front
	a dumpsys gfxinfo "$pkg" reset >/dev/null
}

# frames SCREEN [moving]: the janky share and the frame times of what happened since reset.
frames() {
	local info total
	front
	info=$(a dumpsys gfxinfo "$pkg")
	total=$(awk -F': ' '/Total frames rendered/ { print $2; exit }' <<<"$info")
	[[ $total =~ ^[0-9]+$ ]] || die "could not read the frames of $1"
	if [ -z "${2:-}" ]; then
		note "$1_frames" "$total"
		return
	fi
	[ "$total" -gt 0 ] || die "$1 drew no frame: the gesture moved nothing"
	note "$1_janky_pct" "$(sed -n 's/^ *Janky frames: [0-9]* (\([0-9.]*\)%).*/\1/p' <<<"$info" | head -1)"
	note "$1_p90_ms" "$(sed -n 's/^ *90th percentile: \([0-9]*\)ms.*/\1/p' <<<"$info" | head -1)"
	note "$1_p99_ms" "$(sed -n 's/^ *99th percentile: \([0-9]*\)ms.*/\1/p' <<<"$info" | head -1)"
}

crashed_before=$(crashes)
# Only cached apps are stopped, so two builds are measured alike.
a am kill-all >/dev/null

for _ in $(seq "$runs"); do
	a am force-stop "$pkg"
	nap 2
	start=$(a am start -W -n "$pkg/com.tmplayer.MainActivity" | awk -F': ' '/TotalTime/ { print $2 }')
	note cold_start_ms "$start"
	nap 6
done
nap 8
front

reset
nap 30
frames home_rest

for _ in $(seq "$runs"); do
	reset
	for _ in 1 2 3 4 5; do
		swipe 540 1900 540 700 250
		nap 0.7
	done
	for _ in 1 2 3 4 5 6; do
		swipe 540 700 540 1900 250
		nap 0.7
	done
	frames home_scroll moving
	nap 1

	reset
	for _ in 1 2 3 4 5 6; do
		swipe 900 700 200 700 200
		nap 1
	done
	frames carousel moving

	reset
	for _ in 1 2 3; do
		for x in 428 876 204; do
			tap "$x"
			nap 1
		done
	done
	frames tabs moving

	tap 428
	nap 2
	reset
	for _ in 1 2 3 4 5; do
		swipe 540 1900 540 700 250
		nap 0.7
	done
	frames chats_scroll moving
	tap 204
	nap 2
done

front
note memory_pss_kb "$(a dumpsys meminfo "$pkg" | awk '/TOTAL PSS:/ { print $3; exit } /TOTAL:/ { print $2; exit } /^ *TOTAL / { print $2; exit }')"

for f in "$work"/*; do
	echo "$(basename "$f") $(median "$f")"
done >"$work/.results"
cp "$work/.results" "$results"

failed=0
if [ "$(crashes)" -gt "$crashed_before" ]; then
	echo "FAIL $pkg crashed during the run"
	failed=1
fi

if [ -z "$save" ]; then
	# A number is worse when it grew by more than TOLERANCE percent and by more than the noise
	# floor of its unit. A metric of the baseline that was not measured fails too.
	awk -v tol="$tolerance" '
		function floor(name) {
			if (name ~ /_pct$/) return 1
			if (name ~ /_kb$/) return 5000
			if (name ~ /_frames$/) return 10
			if (name == "cold_start_ms") return 50
			return 2
		}
		NR == FNR { now[$1] = $2; next }
		/^[[:space:]]*(#|$)/ { next }
		NF != 2 || $2 !~ /^[0-9]+(\.[0-9]+)?$/ { print "speed-check: bad baseline line: " $0; bad = 2; exit }
		{
			seen++
			if (!($1 in now)) { print "FAIL " $1 " not measured"; bad = 1; next }
			allowed = $2 * tol / 100
			if (allowed < floor($1)) allowed = floor($1)
			verdict = now[$1] - $2 > allowed ? "FAIL" : "ok"
			if (verdict == "FAIL") bad = 1
			printf "%-4s %-22s %s (baseline %s)\n", verdict, $1, now[$1], $2
		}
		END { if (!seen && bad != 2) { print "speed-check: the baseline holds no number"; bad = 2 }; exit bad }
	' "$work/.results" "$baseline" || {
		status=$?
		[ "$status" -eq 1 ] || exit "$status"
		failed=1
	}
else
	cat "$results"
fi
exit "$failed"
