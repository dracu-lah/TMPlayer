#!/usr/bin/env bash
# Head-to-head A/B benchmark comparing Wave-2 Stock TDLib 1.8.70 against Custom-Patched TDLib
# 1.8.70 (512 KiB streaming parts on >= 8 MiB downloads + 0 ms priority-32 initial stagger) across
# small (~150 MB), medium (~700 MB), and large (~2.5 GB) remote MKV/MP4 items:
#   1. Cold tap (0 bytes cached -> 3-hop demuxer open + 250 ms initial playback buffer)
#   2. Detail -> Play warmed (StreamWarmup 512 KiB head + container index -> HotSliceCache -> Play)
#   3. Uncached mid-file seek (keyframe seek into uncached middle of stream + 1,000 ms seek buffer)
#
# Uses an ABBA crossover block order (Stock first half, Custom first half, Custom second half,
# Stock second half) over the real signed-in Desktop TDLib session when idle, never touching any
# already-downloaded file, SettingsStore, or chat state, and deleting temporary benchmark slices
# after every trial.
#
# Usage: scripts/bench-tdlib-ab.sh [--trials N] [--stock-so PATH] [--custom-so PATH] [--out-dir DIR]
set -euo pipefail

trials=10
stock_so="${HOME}/.cache/tmplayer-natives/tdlib/libtdjsonjava.so"
custom_so="/tmp/opencode/tdlib-custom-W2.4/tdlib/libtdjsonjava.so"
out_dir=""

while [ "$#" -gt 0 ]; do
	case "$1" in
	--trials)
		trials="${2:?missing value for --trials}"
		shift 2
		;;
	--stock-so)
		stock_so="${2:?missing value for --stock-so}"
		shift 2
		;;
	--custom-so)
		custom_so="${2:?missing value for --custom-so}"
		shift 2
		;;
	--out-dir)
		out_dir="${2:?missing value for --out-dir}"
		shift 2
		;;
	-h | --help)
		echo "usage: $0 [--trials N] [--stock-so PATH] [--custom-so PATH] [--out-dir DIR]"
		exit 0
		;;
	*)
		echo "unknown argument: $1" >&2
		exit 2
		;;
	esac
done

case "$trials" in
'' | *[!0-9]*)
	echo "--trials must be a positive integer, got '$trials'" >&2
	exit 2
	;;
esac
if [ "$trials" -lt 2 ]; then
	echo "--trials must be at least 2, got $trials" >&2
	exit 2
fi

root=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
java_home="${JAVA_HOME:-$HOME/.jdks/jdk-21.0.12+8}"
if [ ! -x "$java_home/bin/java" ]; then
	echo "JDK 21 not found at $java_home; set JAVA_HOME" >&2
	exit 1
fi
export JAVA_HOME="$java_home"

if [ ! -f "$stock_so" ]; then
	echo "missing stock libtdjsonjava.so at $stock_so (run scripts/build-tdlib-linux.sh --no-patch-streaming)" >&2
	exit 1
fi
if [ ! -f "$custom_so" ]; then
	echo "missing custom libtdjsonjava.so at $custom_so (run scripts/build-tdlib-linux.sh --patch-streaming)" >&2
	exit 1
fi

data_dir="${XDG_DATA_HOME:-$HOME/.local/share}/TMPlayer"
if [ ! -f "$data_dir/tdlib/td.binlog" ] || [ ! -f "$data_dir/chat-grids.json" ]; then
	echo "no signed-in Desktop TMPlayer session with chat-grids.json found at $data_dir" >&2
	exit 1
fi

if command -v fuser >/dev/null 2>&1; then
	if fuser "$data_dir/instance.lock" "$data_dir/tdlib/db.sqlite" >/dev/null 2>&1; then
		echo "Desktop TMPlayer is currently holding $data_dir; close it before running A/B benchmarks" >&2
		exit 1
	fi
fi

run_heavy() {
	if [ "${TM_BENCH_IN_HEAVY:-0}" = "1" ] || [ ! -x /tmp/opencode/run-heavy.sh ]; then
		"$@"
	else
		TM_BENCH_IN_HEAVY=1 /tmp/opencode/run-heavy.sh "$@"
	fi
}

work="$(mktemp -d "${TMPDIR:-/tmp}/tm-bench-tdlib.XXXXXX")"
keep_out=false
if [ -n "$out_dir" ]; then
	mkdir -p "$out_dir"
	keep_out=true
else
	out_dir="$work/out"
	mkdir -p "$out_dir"
fi

cleanup() {
	if ! $keep_out; then
		rm -rf "$work"
	else
		rm -rf "$work/jars-stock" "$work/jars-custom" "$work/classes" "$work/idx-cache" "$work/thumb-cache"
	fi
}
trap cleanup EXIT

echo "== Stock TDLib:  $(sha256sum "$stock_so" | cut -d' ' -f1) ($stock_so)"
echo "== Custom TDLib: $(sha256sum "$custom_so" | cut -d' ' -f1) ($custom_so)"

init_gradle="$work/bench-cp.init.gradle"
cat >"$init_gradle" <<'EOF'
allprojects { p ->
    p.afterEvaluate {
        if (p.path == ":desktop") {
            p.tasks.register("printBenchRuntimeClasspath") { t ->
                t.dependsOn(p.configurations.getByName("runtimeClasspath"))
                t.dependsOn("classes")
                t.doLast {
                    println("BENCH_RUNTIME_CP=" + p.configurations.getByName("runtimeClasspath").asPath)
                    println("BENCH_MAIN_OUT=" + p.sourceSets.getByName("main").output.asPath)
                }
            }
        }
    }
}
EOF

daemon_base="${TM_GRADLE_DAEMON_DIR:-/tmp/claude-1000/gdr-W2.4}"
mkdir -p "$root/build/tmp-tests"

echo "== Compiling :desktop classes and resolving runtime classpath"
cp_out="$work/cp.txt"
run_heavy env JAVA_HOME="$java_home" "$root/gradlew" \
	-p "$root" \
	-Dorg.gradle.daemon.registry.base="$daemon_base" \
	-Djava.io.tmpdir="$root/build/tmp-tests" \
	--max-workers=2 \
	--offline \
	--init-script "$init_gradle" \
	:desktop:classes :desktop:printBenchRuntimeClasspath >"$cp_out"

runtime_cp="$(sed -n 's/^BENCH_RUNTIME_CP=//p' "$cp_out" | tail -n 1)"
main_out="$(sed -n 's/^BENCH_MAIN_OUT=//p' "$cp_out" | tail -n 1)"
if [ -z "$runtime_cp" ] || [ -z "$main_out" ]; then
	echo "failed to resolve :desktop runtime classpath" >&2
	exit 1
fi

full_cp="$main_out:$runtime_cp"

tdl_jar="$(printf '%s' "$runtime_cp" | tr ':' '\n' | grep 'tdl-coroutines-jvm-.*\.jar$' | head -n 1)"
if [ -z "$tdl_jar" ] || [ ! -f "$tdl_jar" ]; then
	echo "failed to locate tdl-coroutines-jvm jar in runtimeClasspath" >&2
	exit 1
fi

make_variant_jar() {
	local label="$1"
	local so_path="$2"
	local dest_dir="$work/jars-$label"
	mkdir -p "$dest_dir/stage/linux/x64"
	cp "$tdl_jar" "$dest_dir/tdl-coroutines-jvm.jar"
	cp "$so_path" "$dest_dir/stage/linux/x64/libtdjsonjava.so"
	"$java_home/bin/jar" -uf "$dest_dir/tdl-coroutines-jvm.jar" -C "$dest_dir/stage" linux/x64/libtdjsonjava.so
	rm -rf "$dest_dir/stage"
}

echo "== Packaging isolated Stock and Custom tdl-coroutines-jvm jars"
make_variant_jar stock "$stock_so"
make_variant_jar custom "$custom_so"

swap_cp() {
	local variant_jar="$1"
	python3 - "$full_cp" "$tdl_jar" "$variant_jar" <<'PY'
import sys
cp, old_jar, new_jar = sys.argv[1], sys.argv[2], sys.argv[3]
parts = [new_jar if p == old_jar else p for p in cp.split(":") if p]
print(":".join(parts))
PY
}

stock_cp="$(swap_cp "$work/jars-stock/tdl-coroutines-jvm.jar")"
custom_cp="$(swap_cp "$work/jars-custom/tdl-coroutines-jvm.jar")"

candidates_file="$out_dir/candidates.tsv"
python3 - "$data_dir/chat-grids.json" "$candidates_file" <<'PY'
import json, pathlib, sys

grids_path = pathlib.Path(sys.argv[1])
out_path = pathlib.Path(sys.argv[2])
data = json.loads(grids_path.read_text())

buckets = [
    ("small_150mb", 150_000_000, 100_000_000, 240_000_000),
    ("medium_700mb", 700_000_000, 500_000_000, 950_000_000),
    ("large_2500mb", 2_500_000_000, 1_800_000_000, 3_400_000_000),
]

rows = []
for g in data.get("grids") or []:
    for it in g.get("items") or []:
        if it.get("loc") not in ("", "Remote", None):
            continue
        if not it.get("save", True):
            continue
        sz = int(it.get("s") or 0)
        cid = int(it.get("c") or 0)
        mid = int(it.get("m") or 0)
        if sz <= 0 or cid == 0 or mid <= 0:
            continue
        rows.append((sz, cid, mid))

lines = []
for name, target, lo, hi in buckets:
    cands = sorted(
        [r for r in rows if lo <= r[0] <= hi],
        key=lambda r: abs(r[0] - target),
    )[:12]
    if not cands:
        raise SystemExit(f"No remote candidates in chat-grids.json for bucket {name}")
    for sz, cid, mid in cands:
        lines.append(f"{name}\t{sz}\t{cid}\t{mid}")

out_path.write_text("\n".join(lines) + "\n")
print(f"Wrote {len(lines)} candidate messages across 3 size buckets")
PY

bench_kt="$work/BenchMain.kt"
cat >"$bench_kt" <<'EOF'
package com.tmplayer.bench

import com.tmplayer.data.Accounts
import com.tmplayer.data.AuthState
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.MediaItem
import com.tmplayer.data.Td
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.desktop.desktopCredentials
import com.tmplayer.desktop.desktopDeviceInfo
import com.tmplayer.desktop.os.AppExit
import com.tmplayer.desktop.player.TdStreamBytes
import com.tmplayer.player.HotSliceCache
import com.tmplayer.player.StreamIndex
import com.tmplayer.player.StreamWarmup
import com.tmplayer.player.TdByteWindow
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationStateClosed
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.OptionValueString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.roundToLong

private data class PickedTarget(
    val bucket: String,
    val chatId: Long,
    val messageId: Long,
    val fileId: Int,
    val sizeBytes: Long,
    val durationSec: Int,
    val ext: String,
)

fun main(args: Array<String>) {
    require(args.size >= 6) {
        "usage: BenchMain <mode:discover|run> <variant> <candidatesOrPickedTsv> <trialStart> <trialEnd> <outFile> [tempDir]"
    }
    val mode = args[0]
    val variant = args[1]
    val inputTsv = File(args[2])
    val trialStart = args[3].toInt()
    val trialEnd = args[4].toInt()
    val outFile = File(args[5])
    val tempDir = File(args.getOrElse(6) { System.getProperty("java.io.tmpdir") })
    val idxDir = File(tempDir, "idx-cache").apply { mkdirs() }
    val thumbDir = File(tempDir, "thumb-cache").apply { mkdirs() }

    StreamIndex.cacheDir = idxDir
    HomeThumbs.dir = thumbDir
    StreamWarmup.allowed = { true }
    StreamWarmup.lowStorage = { false }
    StreamWarmup.unmetered = { true }

    Accounts.open(File(DesktopPaths.dataDir, "accounts"))
    Td.start(DesktopPaths, desktopDeviceInfo(), desktopCredentials())

    var exitCode = 0
    try {
        runBlocking {
            withTimeout(45_000L) {
                Td.auth.first { it is AuthState.Ready }
            }
            val td = Td.client
            val ver = ((td.getOption("version") as? TdlResult.Success)?.result as? OptionValueString)?.value ?: "?"
            val commit = ((td.getOption("commit_hash") as? TdlResult.Success)?.result as? OptionValueString)?.value ?: "?"
            println("[$variant] TDLib ready: version=$ver commit=$commit")

            if (mode == "discover") {
                val picked = discoverTargets(td, inputTsv)
                outFile.writeText(
                    picked.joinToString("\n") { t ->
                        listOf(
                            t.bucket,
                            t.chatId.toString(),
                            t.messageId.toString(),
                            t.sizeBytes.toString(),
                            t.durationSec.toString(),
                            t.ext,
                        ).joinToString("\t")
                    } + "\n",
                )
                println("[$variant] Discovered ${picked.size} clean remote targets")
            } else {
                val targets = loadPickedTargets(td, inputTsv)
                warmDcsOnce(td, targets)
                runTrials(td, variant, targets, trialStart, trialEnd, outFile)
            }

            shutdownTdCleanly(td)
        }
    } catch (t: Throwable) {
        t.printStackTrace()
        exitCode = 1
        val _ = runCatching {
            runBlocking { shutdownTdCleanly(Td.client) }
        }
    }
    AppExit.now(exitCode)
}

private suspend fun discoverTargets(td: TdlClient, candidatesTsv: File): List<PickedTarget> {
    val byBucket = LinkedHashMap<String, MutableList<Triple<Long, Long, Long>>>()
    for (line in candidatesTsv.readLines()) {
        if (line.isBlank()) continue
        val p = line.split('\t')
        if (p.size < 4) continue
        byBucket.getOrPut(p[0]) { ArrayList() }.add(Triple(p[1].toLong(), p[2].toLong(), p[3].toLong()))
    }
    val out = ArrayList<PickedTarget>()
    for ((bucket, list) in byBucket) {
        var fallback: PickedTarget? = null
        var chosen: PickedTarget? = null
        var triedWarm = 0
        for ((_, chatId, msgId) in list) {
            val resolved = resolveMessageVideo(td, bucket, chatId, msgId, requireUncached = true) ?: continue
            if (fallback == null) fallback = resolved
            if (triedWarm < 4) {
                triedWarm++
                resetFileCold(td, resolved.fileId)
                val warmOk = runCatching {
                    val ms = runWarmupAndAwaitSlices(td, resolved, headTimeoutMs = 10_000L, indexWaitMs = 5_000L)
                    ms < 5_000L
                }.getOrDefault(false)
                resetFileCold(td, resolved.fileId)
                if (warmOk) {
                    chosen = resolved
                    break
                }
            }
        }
        val pick = chosen ?: fallback
        check(pick != null) { "Could not find an uncached playable MKV/MP4 target for bucket $bucket" }
        out.add(pick)
    }
    return out
}

private suspend fun loadPickedTargets(td: TdlClient, pickedTsv: File): List<PickedTarget> {
    val out = ArrayList<PickedTarget>()
    for (line in pickedTsv.readLines()) {
        if (line.isBlank()) continue
        val p = line.split('\t')
        if (p.size < 6) continue
        val bucket = p[0]
        val chatId = p[1].toLong()
        val msgId = p[2].toLong()
        val resolved = resolveMessageVideo(td, bucket, chatId, msgId, requireUncached = false)
            ?: error("Target message $chatId/$msgId in bucket $bucket could not be resolved")
        out.add(resolved)
    }
    return out
}

private suspend fun resolveMessageVideo(
    td: TdlClient,
    bucket: String,
    chatId: Long,
    messageId: Long,
    requireUncached: Boolean,
): PickedTarget? {
    val msgRes = td.getMessage(chatId, messageId)
    val msg = (msgRes as? TdlResult.Success)?.result ?: return null
    if (!msg.canBeSaved) return null
    val content = msg.content
    var tdFile: TdFile? = null
    var durationSec = 0
    var fileName = ""
    var mimeType = ""
    when (content) {
        is MessageVideo -> {
            tdFile = content.video.video
            durationSec = content.video.duration
            fileName = content.video.fileName
            mimeType = content.video.mimeType
        }
        is MessageDocument -> {
            tdFile = content.document.document
            fileName = content.document.fileName
            mimeType = content.document.mimeType
        }
        else -> return null
    }
    val f0 = tdFile
    val latest = (td.getFile(f0.id) as? TdlResult.Success)?.result ?: f0
    val size = if (latest.size > 0) latest.size else latest.expectedSize
    if (size <= 0L) return null
    if (latest.local.isDownloadingCompleted) return null
    if (requireUncached && (latest.local.downloadedSize > 0L || latest.local.path.isNotBlank())) return null
    val lowerName = fileName.lowercase(Locale.ROOT)
    val lowerMime = mimeType.lowercase(Locale.ROOT)
    val ext = when {
        lowerName.endsWith(".mkv") || "matroska" in lowerMime -> "mkv"
        lowerName.endsWith(".mp4") || "mp4" in lowerMime -> "mp4"
        else -> return null
    }
    if (content is MessageVideo && durationSec < 120) return null
    return PickedTarget(
        bucket = bucket,
        chatId = chatId,
        messageId = messageId,
        fileId = latest.id,
        sizeBytes = size,
        durationSec = durationSec.coerceAtLeast(600),
        ext = ext,
    )
}

private suspend fun warmDcsOnce(td: TdlClient, targets: List<PickedTarget>) {
    for (t in targets) {
        resetFileCold(td, t.fileId)
        val res = td.downloadFile(t.fileId, 16, 0L, 4096L, false)
        if (res is TdlResult.Success) {
            withTimeoutOrNull(8_000L) {
                while (true) {
                    val prefix = (td.getFileDownloadedPrefixSize(t.fileId, 0L) as? TdlResult.Success)?.result?.size ?: 0L
                    if (prefix >= 4096L) break
                    delay(20L)
                }
            }
        }
        resetFileCold(td, t.fileId)
    }
}

private fun clearWarmupHistory() {
    val _ = runCatching {
        val f = StreamWarmup::class.java.getDeclaredField("warmedAt")
        f.isAccessible = true
        (f.get(StreamWarmup) as? MutableMap<*, *>)?.clear()
    }
}

private suspend fun resetFileCold(td: TdlClient, fileId: Int) {
    StreamWarmup.release(fileId)
    clearWarmupHistory()
    TdByteWindow.purgeWarmState()
    HotSliceCache.clear()
    StreamIndex.clearAllCached()
    val _ = td.cancelDownloadFile(fileId, false)
    val _ = td.deleteFile(fileId)
    withTimeoutOrNull(5_000L) {
        while (true) {
            val f = (td.getFile(fileId) as? TdlResult.Success)?.result ?: break
            if (!f.local.isDownloadingActive && f.local.downloadedSize == 0L) break
            val _ = td.cancelDownloadFile(fileId, false)
            val _ = td.deleteFile(fileId)
            delay(25L)
        }
    }
    TdByteWindow.purgeWarmState()
    HotSliceCache.clear()
    StreamIndex.clearAllCached()
}

private data class DemuxOpenResult(
    val elapsedMs: Long,
    val entry: StreamIndex.Entry?,
)

private suspend fun readFullyFromStream(
    stream: TdStreamBytes,
    offset: Long,
    length: Int,
    timeoutMs: Long = 30_000L,
): ByteArray = withTimeout(timeoutMs) {
    val clamped = minOf(length.toLong(), (stream.size - offset).coerceAtLeast(0L)).toInt()
    if (clamped <= 0) return@withTimeout ByteArray(0)
    val out = ByteArray(clamped)
    var pos = offset
    var dst = 0
    var rem = clamped
    while (rem > 0 && pos < stream.size) {
        val avail = stream.cachedAvailable(pos) ?: stream.awaitBytesAt(pos)
        if (avail <= 0L) error("EOF waiting for bytes at $pos")
        val chunk = minOf(rem.toLong(), avail, 65_536L).toInt()
        val got = stream.read(pos, out, dst, chunk)
        if (got <= 0) error("Zero read at $pos")
        pos += got
        dst += got
        rem -= got
    }
    if (dst == clamped) out else out.copyOf(dst)
}

/**
 * Executes the exact Wave-2 demuxer + first-frame buffer read sequence that Android Media3
 * (`TdDataSource`) and Desktop `libmpv` (`TdMediaData` / `StreamInput`) perform on open:
 *   1. Open hop 1: read `512 KiB` head (`EBML + SeekHead + Tracks` or MP4 `ftyp + moov/mdat`).
 *   2. Open hop 2 (when `StreamIndex.locate` points at trailing `Cues` or `moov`): close/reopen
 *      (exercising `TdByteWindow` warm `FileSession`) and read the exact container index slice
 *      (0 ms RAM hit from `HotSliceCache` when warmed, or `TdByteWindow.probeAt` when cold).
 *   3. Open hop 3: close/reopen at `Cluster 0` and read initial A/V packet bytes past `512 KiB`
 *      matching Wave-2's two-tier initial buffer (`250 ms` cold / `100 ms` warmed).
 */
private suspend fun measureOpenToFirstFrame(
    td: TdlClient,
    target: PickedTarget,
    warmed: Boolean,
): DemuxOpenResult {
    val t0 = System.nanoTime()
    val size = target.sizeBytes
    val headLen = minOf(StreamWarmup.HEAD_BYTES, size).toInt()

    // Hop 1: container header
    val headBytes = run {
        val s1 = TdStreamBytes(td, target.fileId, canBeSaved = true)
        try {
            s1.start()
            readFullyFromStream(s1, 0L, headLen)
        } finally {
            s1.close()
        }
    }

    // Hop 2: trailing container index (MKV Cues / MP4 moov), if outside head
    val located = StreamIndex.locate(headBytes, size)
    var finalIndex: StreamIndex.Range? = located
    var indexBytes: ByteArray? = null
    if (located != null) {
        val s2 = TdStreamBytes(td, target.fileId, canBeSaved = true)
        try {
            s2.start()
            val probeHeader = readFullyFromStream(s2, located.start, minOf(16_384L, located.length).toInt())
            val exactLen = StreamIndex.exactIndexLength(probeHeader)
            val wantLen = if (exactLen != null && exactLen > 0L) {
                minOf(size - located.start, minOf(exactLen, StreamIndex.MAX_CUES_BYTES))
            } else {
                located.length
            }.toInt()
            finalIndex = StreamIndex.Range(located.start, located.start + wantLen)
            indexBytes = if (wantLen <= probeHeader.size) {
                probeHeader.copyOf(wantLen)
            } else {
                val rest = readFullyFromStream(s2, located.start + probeHeader.size, wantLen - probeHeader.size)
                ByteArray(wantLen).also {
                    probeHeader.copyInto(it, 0, 0, probeHeader.size)
                    rest.copyInto(it, probeHeader.size, 0, rest.size)
                }
            }
        } finally {
            s2.close()
        }
    }

    val entry = StreamIndex.extractEntry(headBytes, indexBytes, finalIndex, size)
    val realDurationMs = entry?.cueTimesMs?.lastOrNull()?.takeIf { it >= 30_000L }
        ?: (target.durationSec.coerceAtLeast(600) * 1000L)
    val bytesPerSec = (size * 1000L / realDurationMs).coerceIn(128L * 1024, 6L * 1024 * 1024)
    val bufferTargetMs = if (warmed) 100L else 250L
    val extraClusterBytes = (bytesPerSec * bufferTargetMs / 1000L).coerceIn(192L * 1024, 1024L * 1024)
    val firstFrameEnd = minOf(size, headLen.toLong() + extraClusterBytes)

    // Hop 3: Cluster 0 / mdat packets up to initial playback buffer threshold
    if (firstFrameEnd > headLen) {
        val s3 = TdStreamBytes(td, target.fileId, canBeSaved = true)
        try {
            s3.start()
            val _ = readFullyFromStream(s3, headLen.toLong(), (firstFrameEnd - headLen).toInt())
        } finally {
            s3.close()
        }
    }

    val elapsedMs = ((System.nanoTime() - t0) / 1_000_000.0).roundToLong()
    return DemuxOpenResult(elapsedMs, entry)
}

/**
 * Seeks into an uncached mid-file keyframe offset (`35% .. 71%` across trials 1..10, resolved from
 * the container's parsed `Cues`/`moov` keyframe table when available) and reads Wave-2's `1,000 ms`
 * post-start seek playback buffer (`AheadFirstLoadControl` / `CACHE_PAUSE_WAIT_STEADY_SEC`).
 */
private suspend fun measureUncachedMidFileSeek(
    td: TdlClient,
    target: PickedTarget,
    entry: StreamIndex.Entry?,
    trial: Int,
): Long {
    val size = target.sizeBytes
    val realDurationMs = entry?.cueTimesMs?.lastOrNull()?.takeIf { it >= 30_000L }
        ?: (target.durationSec.coerceAtLeast(600) * 1000L)
    val pct = 0.35 + ((trial - 1) % 10) * 0.04
    val targetMs = (realDurationMs * pct).roundToLong().coerceIn(15_000L, (realDurationMs - 20_000L).coerceAtLeast(15_000L))
    var seekOffset = entry?.offsetAt(targetMs)
        ?: ((size * pct).roundToLong().let { it - (it % 4096L) })
    seekOffset = seekOffset.coerceIn(StreamWarmup.HEAD_BYTES * 4, (size - 2L * 1024 * 1024).coerceAtLeast(StreamWarmup.HEAD_BYTES))

    val alreadyOnDisk = (td.getFileDownloadedPrefixSize(target.fileId, seekOffset) as? TdlResult.Success)?.result?.size ?: 0L
    if (alreadyOnDisk > 0L) {
        seekOffset = ((seekOffset + 16L * 1024 * 1024).coerceAtMost(size - 2L * 1024 * 1024))
    }

    val bytesPerSec = (size * 1000L / realDurationMs).coerceIn(256L * 1024, 6L * 1024 * 1024)
    val seekBufferBytes = (bytesPerSec * 1000L / 1000L).coerceIn(512L * 1024, 1024L * 1024).toInt()

    val t0 = System.nanoTime()
    val s = TdStreamBytes(td, target.fileId, canBeSaved = true)
    try {
        s.start(from = seekOffset)
        val _ = readFullyFromStream(s, seekOffset, seekBufferBytes)
    } finally {
        s.close()
        StreamWarmup.release(target.fileId)
    }
    return ((System.nanoTime() - t0) / 1_000_000.0).roundToLong()
}

private suspend fun runWarmupAndAwaitSlices(td: TdlClient, t: PickedTarget, headTimeoutMs: Long = 15_000L, indexWaitMs: Long = 9_500L): Long {
    val item = MediaItem(
        chatId = t.chatId,
        messageId = t.messageId,
        fileId = t.fileId,
        title = t.bucket,
        sizeBytes = t.sizeBytes,
        durationSec = t.durationSec,
        mimeType = if (t.ext == "mkv") "video/x-matroska" else "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = "${t.bucket}.${t.ext}",
        canBeSaved = true,
        width = 1920,
        height = 1080,
    )
    val stamp = Accounts.stamp
    val wantHead = minOf(StreamWarmup.HEAD_BYTES, t.sizeBytes)
    val t0 = System.nanoTime()
    StreamWarmup.warm(item)
    var indexRange: StreamIndex.Range? = null
    withTimeout(headTimeoutMs) {
        while (true) {
            val headAvail = HotSliceCache.availableAt(stamp, t.fileId, 0L)
            if (headAvail >= wantHead) {
                val headBuf = ByteArray(wantHead.toInt())
                val got = HotSliceCache.read(stamp, t.fileId, 0L, headBuf, 0, headBuf.size)
                indexRange = if (got >= 16) StreamIndex.locate(headBuf, t.sizeBytes) else null
                break
            }
            delay(5L)
        }
    }
    val located = indexRange
    if (located != null) {
        val _ = withTimeoutOrNull(indexWaitMs) {
            while (HotSliceCache.availableAt(stamp, t.fileId, located.start) <= 0L) {
                delay(10L)
            }
        }
    }
    // Cancel StreamWarmup's background keepGoing immediately so Detail->Play measures exact
    // head+index warm-up without arbitrary extra body megabytes.
    StreamWarmup.claim(t.fileId)
    val _ = td.cancelDownloadFile(t.fileId, false)
    StreamWarmup.release(t.fileId)
    return ((System.nanoTime() - t0) / 1_000_000.0).roundToLong()
}

private suspend fun runTrials(
    td: TdlClient,
    variant: String,
    targets: List<PickedTarget>,
    trialStart: Int,
    trialEnd: Int,
    outFile: File,
) {
    for (trial in trialStart..trialEnd) {
        for (target in targets) {
            var floodWaits = 0
            var errors = 0
            var coldTapMs = -1L
            var seekMs = -1L
            var warmupMs = -1L
            var warmPlayMs = -1L

            // Phase 1: Cold Tap -> First Frame, followed by Uncached Mid-File Keyframe Seek
            val resolved1 = resolveMessageVideo(td, target.bucket, target.chatId, target.messageId, requireUncached = false)
                ?: target
            resetFileCold(td, resolved1.fileId)
            try {
                val coldOpen = measureOpenToFirstFrame(td, resolved1, warmed = false)
                coldTapMs = coldOpen.elapsedMs
                seekMs = measureUncachedMidFileSeek(td, resolved1, coldOpen.entry, trial)
            } catch (e: Throwable) {
                val msg = e.message.orEmpty()
                if ("420" in msg || "429" in msg || "FLOOD" in msg.uppercase(Locale.ROOT) || "Too Many Requests" in msg) {
                    floodWaits++
                }
                errors++
                println("[$variant] trial=$trial bucket=${target.bucket} cold/seek error: ${e.message}")
            } finally {
                resetFileCold(td, resolved1.fileId)
            }

            // Phase 2: Detail Warm-Up (512 KiB head + Cues/moov) -> Play First Frame
            val resolved2 = resolveMessageVideo(td, target.bucket, target.chatId, target.messageId, requireUncached = false)
                ?: target
            resetFileCold(td, resolved2.fileId)
            try {
                warmupMs = runWarmupAndAwaitSlices(td, resolved2)
                warmPlayMs = measureOpenToFirstFrame(td, resolved2, warmed = true).elapsedMs
            } catch (e: Throwable) {
                val msg = e.message.orEmpty()
                if ("420" in msg || "429" in msg || "FLOOD" in msg.uppercase(Locale.ROOT) || "Too Many Requests" in msg) {
                    floodWaits++
                }
                errors++
                println("[$variant] trial=$trial bucket=${target.bucket} warm/play error: ${e.message}")
            } finally {
                resetFileCold(td, resolved2.fileId)
            }

            val sizeMb = String.format(Locale.ROOT, "%.1f", resolved2.sizeBytes / 1_000_000.0)
            val line = buildString {
                append('{')
                append("\"variant\":\"").append(variant).append("\",")
                append("\"trial\":").append(trial).append(',')
                append("\"bucket\":\"").append(target.bucket).append("\",")
                append("\"size_mb\":").append(sizeMb).append(',')
                append("\"ext\":\"").append(target.ext).append("\",")
                append("\"cold_tap_ms\":").append(coldTapMs).append(',')
                append("\"warmup_ms\":").append(warmupMs).append(',')
                append("\"warm_play_ms\":").append(warmPlayMs).append(',')
                append("\"uncached_seek_ms\":").append(seekMs).append(',')
                append("\"flood_waits\":").append(floodWaits).append(',')
                append("\"errors\":").append(errors)
                append("}\n")
            }
            FileOutputStream(outFile, true).use { fos ->
                fos.write(line.toByteArray(StandardCharsets.UTF_8))
                fos.fd.sync()
            }
            println(
                "[$variant] trial=$trial bucket=${target.bucket} (${sizeMb}MB ${target.ext}) " +
                    "cold=${coldTapMs}ms warmup=${warmupMs}ms warm_play=${warmPlayMs}ms seek=${seekMs}ms " +
                    "flood=$floodWaits err=$errors",
            )
        }
    }
}

private suspend fun shutdownTdCleanly(td: TdlClient) {
    val closedWait = CoroutineScope(Dispatchers.IO).async {
        withTimeoutOrNull(10_000L) {
            td.authorizationStateUpdates.first { it.authorizationState is AuthorizationStateClosed }
        }
    }
    val _ = runCatching {
        val scopeField = Td::class.java.getDeclaredField("scope")
        scopeField.isAccessible = true
        (scopeField.get(Td) as? CoroutineScope)?.cancel()
    }
    val _ = runCatching { td.close() }
    closedWait.await()
}
EOF

echo "== Compiling Kotlin benchmark harness"
kotlin_ver="$(sed -n 's/^kotlin = "\(.*\)"$/\1/p' "$root/gradle/libs.versions.toml")"
gradle_cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
kotlinc_cp="$(
	python3 - "$gradle_cache" "$kotlin_ver" <<'PY'
import pathlib, sys
base = pathlib.Path(sys.argv[1]) / "org.jetbrains.kotlin"
ver = sys.argv[2]
names = [
    ("kotlin-compiler-embeddable", ver),
    ("kotlin-stdlib", ver),
    ("kotlin-script-runtime", ver),
    ("kotlin-daemon-embeddable", ver),
]
jars = []
for name, v in names:
    found = sorted((base / name / v).rglob(f"{name}-{v}.jar")) if (base / name / v).exists() else []
    if found:
        jars.append(str(found[0]))
reflect = sorted((base / "kotlin-reflect").rglob("kotlin-reflect-*.jar"))
if reflect:
    jars.append(str(reflect[-1]))
if not jars:
    raise SystemExit("kotlin-compiler-embeddable not found in Gradle cache")
print(":".join(jars))
PY
)"

mkdir -p "$work/classes"
"$java_home/bin/java" -Xmx2g -cp "$kotlinc_cp:$stock_cp" \
	org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
	-no-stdlib \
	-no-reflect \
	-jvm-target 21 \
	-cp "$stock_cp" \
	-d "$work/classes" \
	"$bench_kt"

picked_tsv="$out_dir/picked-targets.tsv"
results_jsonl="$out_dir/results.jsonl"
rm -f "$picked_tsv" "$results_jsonl"

run_jvm_block() {
	local mode="$1"
	local variant="$2"
	local cp_use="$3"
	local in_tsv="$4"
	local t_start="$5"
	local t_end="$6"
	local out_path="$7"
	run_heavy "$java_home/bin/java" \
		-Xmx2g \
		-Djava.awt.headless=true \
		--enable-native-access=ALL-UNNAMED \
		-cp "$work/classes:$cp_use" \
		com.tmplayer.bench.BenchMainKt \
		"$mode" "$variant" "$in_tsv" "$t_start" "$t_end" "$out_path" "$work"
}

echo "== Discovering 3 uncached remote MKV/MP4 targets (~150 MB, ~700 MB, ~2.5 GB)"
run_jvm_block discover stock "$stock_cp" "$candidates_file" 0 0 "$picked_tsv"

half=$((trials / 2))
next=$((half + 1))

echo "== Block 1/4: Stock TDLib trials 1..$half"
run_jvm_block run stock "$stock_cp" "$picked_tsv" 1 "$half" "$results_jsonl"

echo "== Block 2/4: Custom TDLib trials 1..$half"
run_jvm_block run custom "$custom_cp" "$picked_tsv" 1 "$half" "$results_jsonl"

echo "== Block 3/4: Custom TDLib trials $next..$trials"
run_jvm_block run custom "$custom_cp" "$picked_tsv" "$next" "$trials" "$results_jsonl"

echo "== Block 4/4: Stock TDLib trials $next..$trials"
run_jvm_block run stock "$stock_cp" "$picked_tsv" "$next" "$trials" "$results_jsonl"

summary_json="$out_dir/summary.json"
python3 - "$results_jsonl" "$summary_json" <<'PY'
import json, math, pathlib, sys
from collections import defaultdict

rows = [json.loads(line) for line in pathlib.Path(sys.argv[1]).read_text().splitlines() if line.strip()]
summary_path = pathlib.Path(sys.argv[2])

def pct(vals, q):
    if not vals:
        return None
    s = sorted(vals)
    idx = max(0, min(len(s) - 1, math.ceil((q / 100.0) * len(s)) - 1))
    return s[idx]

metrics = ["cold_tap_ms", "warmup_ms", "warm_play_ms", "uncached_seek_ms"]
grouped = defaultdict(lambda: defaultdict(list))
meta = {}
totals = defaultdict(lambda: {"flood_waits": 0, "errors": 0, "trials": 0})

for r in rows:
    v = r["variant"]
    b = r["bucket"]
    meta[b] = {"size_mb": r["size_mb"], "ext": r["ext"]}
    totals[v]["flood_waits"] += int(r.get("flood_waits", 0))
    totals[v]["errors"] += int(r.get("errors", 0))
    totals[v]["trials"] += 1
    for m in metrics:
        val = int(r.get(m, -1))
        if val >= 0:
            grouped[(b, m)][v].append(val)

buckets = ["small_150mb", "medium_700mb", "large_2500mb"]
table = {}
qualifying_wins = []

print("\n=== Stock vs Custom TDLib 1.8.70 A/B Summary (ms) ===")
header = f"{'Bucket':<14} {'Metric':<18} {'Stock p50':>10} {'Custom p50':>11} {'Delta p50':>10} {'Stock p95':>10} {'Custom p95':>11} {'Delta p95':>10}"
print(header)
print("-" * len(header))

for b in buckets:
    if b not in meta:
        continue
    table[b] = {"meta": meta[b], "metrics": {}}
    for m in metrics:
        sv = grouped[(b, m)]["stock"]
        cv = grouped[(b, m)]["custom"]
        sp50, cp50 = pct(sv, 50), pct(cv, 50)
        sp95, cp95 = pct(sv, 95), pct(cv, 95)
        dp50 = (cp50 - sp50) if (sp50 is not None and cp50 is not None) else None
        dp95 = (cp95 - sp95) if (sp95 is not None and cp95 is not None) else None
        table[b]["metrics"][m] = {
            "stock_n": len(sv),
            "custom_n": len(cv),
            "stock_p50": sp50,
            "custom_p50": cp50,
            "delta_p50": dp50,
            "stock_p95": sp95,
            "custom_p95": cp95,
            "delta_p95": dp95,
            "stock_samples": sv,
            "custom_samples": cv,
        }
        print(
            f"{b:<14} {m:<18} {str(sp50):>10} {str(cp50):>11} "
            f"{(f'{dp50:+d}' if dp50 is not None else 'n/a'):>10} "
            f"{str(sp95):>10} {str(cp95):>11} "
            f"{(f'{dp95:+d}' if dp95 is not None else 'n/a'):>10}"
        )
        if m in ("cold_tap_ms", "uncached_seek_ms") and dp50 is not None and dp95 is not None:
            if (-dp50 >= 150) or (-dp95 >= 300):
                qualifying_wins.append({"bucket": b, "metric": m, "gain_p50_ms": -dp50, "gain_p95_ms": -dp95})

# Per-bucket median delta (avoids Simpson's paradox from pooling different file-size distributions)
bucket_deltas = {}
latency_regressions = []
for m in metrics:
    dp50s = [table[b]["metrics"][m]["delta_p50"] for b in buckets if b in table and table[b]["metrics"][m]["delta_p50"] is not None]
    dp95s = [table[b]["metrics"][m]["delta_p95"] for b in buckets if b in table and table[b]["metrics"][m]["delta_p95"] is not None]
    med_dp50 = sorted(dp50s)[len(dp50s) // 2] if dp50s else None
    med_dp95 = sorted(dp95s)[len(dp95s) // 2] if dp95s else None
    bucket_deltas[m] = {"median_delta_p50": med_dp50, "median_delta_p95": med_dp95}
    print(
        f"{'MEDIAN_DELTA':<14} {m:<18} {'-':>10} {'-':>11} "
        f"{(f'{med_dp50:+d}' if med_dp50 is not None else 'n/a'):>10} "
        f"{'-':>10} {'-':>11} "
        f"{(f'{med_dp95:+d}' if med_dp95 is not None else 'n/a'):>10}"
    )
    if m in ("cold_tap_ms", "warm_play_ms", "uncached_seek_ms"):
        for b in buckets:
            if b not in table:
                continue
            dp50 = table[b]["metrics"][m]["delta_p50"]
            dp95 = table[b]["metrics"][m]["delta_p95"]
            if (dp50 is not None and dp50 >= 150) or (dp95 is not None and dp95 >= 300):
                latency_regressions.append({"bucket": b, "metric": m, "regress_p50_ms": dp50, "regress_p95_ms": dp95})

stability_regressions = (
    totals["custom"]["flood_waits"] > 0
    or totals["custom"]["errors"] > totals["stock"]["errors"]
)
med_cold_gain_p50 = -(bucket_deltas["cold_tap_ms"]["median_delta_p50"] or 0)
med_cold_gain_p95 = -(bucket_deltas["cold_tap_ms"]["median_delta_p95"] or 0)
med_seek_gain_p50 = -(bucket_deltas["uncached_seek_ms"]["median_delta_p50"] or 0)
med_seek_gain_p95 = -(bucket_deltas["uncached_seek_ms"]["median_delta_p95"] or 0)

keep_overall = (
    not stability_regressions
    and not latency_regressions
    and (
        med_cold_gain_p50 >= 150
        or med_seek_gain_p50 >= 150
        or med_cold_gain_p95 >= 300
        or med_seek_gain_p95 >= 300
    )
)

verdict = "KEEP_CUSTOM" if keep_overall else "KEEP_STOCK"
print(f"\nStability: stock={dict(totals['stock'])} custom={dict(totals['custom'])}")
print(f"Qualifying bucket wins (>=150ms p50 or >=300ms p95): {qualifying_wins}")
print(f"Bucket latency regressions (>=+150ms p50 or >=+300ms p95): {latency_regressions}")
print(f"Overall Keep/Drop Verdict: {verdict}")

summary_path.write_text(
    json.dumps(
        {
            "totals": dict(totals),
            "buckets": table,
            "bucket_median_deltas": bucket_deltas,
            "qualifying_bucket_wins": qualifying_wins,
            "bucket_latency_regressions": latency_regressions,
            "verdict": verdict,
        },
        indent=2,
    )
    + "\n"
)
PY
