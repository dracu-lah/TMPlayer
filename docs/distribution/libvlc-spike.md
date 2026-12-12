# libVLC as a second Android engine: spike (PR2, 2026-11-15)

> **History. libVLC has been off by default since 2026-12-12; it is not removed.** It was the
> user's call. The code stays and compiles both ways: the Gradle property `-PtmVlc` now defaults to
> false for every variant (release, preview, Play, debug) and `-PtmVlc=true` brings VLC back;
> F-Droid never has it. The VLC, system MediaPlayer and mpv engines on Android sit behind that
> same flag, so with it off no player UI and no Settings row shows them, and no published build
> carries libVLC from the next release on. The player's engine chip offers Auto (default), HW and
> SW per video. This file stays as the record of what was measured, which still applies to a build
> made with the flag. Handing a video to the external VLC app is not affected.
>
> What only libVLC could play and Media3 HW plus the app's FFmpeg software decoders cannot (the
> full list with its "unverified" marks is in `docs/ARCHITECTURE.md`, "Engine switch"): codecs
> outside the FFmpeg decoder list in `docs/BUILDING.md` (for example Indeo, QuickTime's Animation
> and Video, Microsoft Video 1, TrueMotion, Bink, Smacker, Dirac, JPEG 2000), DTS-HD Master Audio
> beyond its DTS core, containers neither Media3's extractors nor the app's libavformat reader
> take (DVD and Blu-ray images and folders, GXF, tracker and MIDI music), and codecs inside AVI or
> FLV that Media3's extractor drops (unverified). In a build without the flag the failure sheet's
> Open in another app is the way out for those.

What was checked before any libVLC code went in, how, and what it means for each store. "Measured"
is something read off the real artefact on this machine; "from docs" is a claim not yet checked on
a device and is marked unverified.

## Answer

**Ship in a build switch, not in every APK yet.** libVLC resolves, runs on the Android 6 floor, has
16 KB aligned 64-bit libraries and fits the app's GPL-3.0 licence. It is left out of the default
build and of every F-Droid or store build (`-PtmFdroid=true`), and goes in with `-PtmVlc=true`,
because:

- it adds about 20 to 24 MB per ABI to the download (45 MB to the universal APK, which is 47.8 MB
  today), and
- none of it has run on the 1 GB TV stick or the phone yet (idle CPU, memory, native crashes).

Not blocked. The user decides when a published APK carries it (see "Decisions for the user").

## Coordinates and version (measured)

- `org.videolan.android:libvlc-all:3.7.8` on Maven Central, AAR, published 2026-11-23,
  92,582,960 bytes (3.7.7 of 2026-10-01, 92,576,688 bytes, was measured first, resolved with Gradle 9
  in a scratch build: `configurations.creating { }` plus
  `vlc("org.videolan.android:libvlc-all:3.7.7@aar")`). 3.7.8 has the same files, POM dependencies and
  minSdk 17, and rebuilds libVLC 3.0.25 from a newer commit (2026-12-05).
  Source: <https://repo1.maven.org/maven2/org/videolan/android/libvlc-all/maven-metadata.xml>.
- 3.7.8 is the newest stable line; `4.0.0-eap29` is newer but an early access build of libVLC 4,
  whose Java API differs, so it is not used.
- The native library inside reports itself as VLC 3.0.25 "Vetinari" (`strings libvlc.so`).
- POM dependencies: `androidx.annotation 1.7.1`, `androidx.legacy:legacy-support-v4 1.0.0` and
  `kotlin-stdlib 2.2.10`, all already in or below what the app has.

## Android floor (measured)

- The AAR's manifest says `minSdkVersion 17`, under the app's 23 (Android 6). No guard needed for
  the library itself.
- `libvlc.so` needs only platform libraries (`libEGL`, `libGLESv2`, `libandroid`, `libmediandk`,
  `liblog`, `libm`, `libdl`, `libc`) plus its own `libc++_shared.so`. `libmediandk` exists from
  API 21. No other dependency of the app ships `libc++_shared.so` (checked against the merged
  native libraries of a debug build), so there is no packaging clash.

## ABIs and size (measured)

The AAR carries `arm64-v8a`, `armeabi-v7a`, `x86` and `x86_64`. The release keeps its two ABIs
(`releaseAbis`), so x86 never ships. Sizes per ABI, raw and deflated (the APK stores native
libraries compressed, `useLegacyPackaging = true`):

| ABI | libvlc.so | libc++_shared.so | libvlcjni.so | Added to the APK (deflated) | Added on the device (extracted) |
| --- | --- | --- | --- | --- | --- |
| arm64-v8a | 45.9 MB | 9.3 MB | 0.1 MB | about 24.2 MB | about 55 MB |
| armeabi-v7a | 39.8 MB | 0.6 MB | 0.1 MB | about 20.5 MB | about 40 MB |
| x86_64 (debug only) | 54.4 MB | 9.0 MB | 0.1 MB | about 25.9 MB | about 63 MB |

Plus 0.3 MB of Java classes and 0.3 MB of assets (Lua scripts, an HRTF file). The universal APK
would grow by about 45 MB; the per-ABI APKs by 20 to 24 MB. Measured on the debug APK, which keeps
all four ABIs: 90.9 MB without libVLC, 190.0 MB with `-PtmVlc=true` (2026-11-15).

## 16 KB page size (measured)

`readelf -lW` on every `.so` in the AAR: all LOAD segments of the 64-bit libraries (`arm64-v8a`,
`x86_64`) are aligned to `0x4000` (16 KB). The 32-bit ones are `0x4000` for `libvlc.so` and
`libvlcjni.so`, `0x1000` for `libc++_shared.so`; Play's requirement is for 64-bit libraries only.
With compressed native libraries the ZIP alignment does not apply. Source:
<https://developer.android.com/guide/practices/page-sizes>.

## Licence (measured, not legal advice)

- The POM declares LGPL-2.1. But `libvlc-all` is one prebuilt `libvlc.so` with VLC's modules and
  contribs linked in, and its strings include x264 (GPL-2.0-or-later), libdvdnav and libdvdread
  (GPL-2.0-or-later) and GPL-3.0-or-later licence banners. So the binary as shipped is treated as
  **GPL-2.0-or-later**, not merely LGPL.
- TMPlayer is GPL-3.0-or-later with an OpenSSL exception (`LICENSE`,
  `LICENSE-OPENSSL-EXCEPTION.md`). GPL-2.0-or-later and LGPL-2.1-or-later code combine with it.
- Obligations when an APK carries it: name it in `THIRD_PARTY_NOTICES.md` with its licence, offer
  the corresponding source of the exact version (VideoLAN's `libvlcjni` tag `3.7.8` and the VLC
  3.0.25 tree it builds), and keep relinking possible: the library stays a separate `.so` loaded by
  name, so a user can drop in a rebuilt one. TMPlayer's own source is public already.
  Sources: <https://code.videolan.org/videolan/libvlcjni>, <https://www.gnu.org/licenses/gpl-faq.html#AllCompatibility>.

## Custom input (measured)

The Java binding has no input callbacks: `org.videolan.libvlc.Media` takes a path or URL
(`String`), an `android.net.Uri`, a `FileDescriptor` or an `AssetFileDescriptor`, nothing else
(`javap` on the AAR's `classes.jar`). `libvlc_media_new_callbacks` is not exposed. So:

- a video not fully downloaded plays from `LoopbackStream` (an `http://127.0.0.1:<port>/<token>/`
  URL, Range requests through the read arbiter), the same server the external player hand-off uses;
- a finished download in the app's own folder plays by file path;
- a finished download in a folder the viewer picked (a `content://` URI) plays by file descriptor.

## HDR, Dolby Vision, passthrough, tunneling (from docs, unverified)

| Feature | libVLC 3 on Android | Source |
| --- | --- | --- |
| HDR10 | Hardware decode through MediaCodec into the Surface, so a TV that shows HDR for ExoPlayer should for VLC too; tone mapping in the OpenGL output when the surface is not direct. Unverified. | VLC 3.0 release notes, <https://www.videolan.org/vlc/releases/3.0.0.html> |
| Dolby Vision | Not supported as Dolby Vision: profile 5 shows wrong colours, profiles 7 and 8 fall back to their HDR10 base layer. The `ff_dovi_*` symbols are FFmpeg's metadata parser, not a renderer. Unverified. | VideoLAN issue tracker, `vlc-android` issues on Dolby Vision |
| Audio passthrough | Yes: `MediaPlayer.setAudioDigitalOutputEnabled` and `canDoPassthrough` (AC-3, E-AC-3, DTS through AudioTrack). Present in the API (measured); behaviour unverified. | `javap` on `MediaPlayer` |
| Tunneled playback | No. The "tunnel" strings in `libvlc.so` are RTSP over HTTP, not MediaCodec tunneling. | `strings libvlc.so` (measured) |
| Frame rate matching | Not in libVLC; TMPlayer's own `FrameRateMatch` works on the Surface and could be applied, not done in this pass. | |

Because of these, the 3D view and anything that needs tunneling or Dolby Vision stays on ExoPlayer
(`EngineSelector` rule 1 already keeps 3D there).

## F-Droid (from docs)

F-Droid builds every app from source and does not accept prebuilt native binaries, whatever their
licence; a library from Maven Central with `.so` files in it is flagged by its scanner. VLC for
Android itself is on F-Droid only because F-Droid builds the whole native tree from source.
TMPlayer's F-Droid build (`-PtmFdroid=true`) therefore leaves libVLC out entirely: the dependency is
not added and the VLC classes are not compiled (`src/novlc`). Building libVLC from source in that
recipe is possible (as `scripts/build-media3ext.sh` does for FFmpeg) but takes an hour and a full
NDK toolchain per build; not done. Sources: <https://f-droid.org/docs/Inclusion_Policy/>,
<https://f-droid.org/docs/Build_Metadata_Reference/#build_scanignore>.

## Google Play (from docs)

- 16 KB: met (above).
- Downloaded code: the library and its Lua scripts are inside the APK and nothing is fetched or
  updated at run time, which the Device and Network Abuse policy allows. VLC's Lua extensions and
  service discovery are not used by TMPlayer. Source:
  <https://support.google.com/googleplay/android-developer/answer/9888379>.
- Data safety: libVLC sends nothing by itself for local files and a 127.0.0.1 stream; no change.
- Size: a store build would be an App Bundle, so each device downloads one ABI (about 20 to 24 MB
  more).

## Risks found, not settled here

- `libvlc.so` exports about 6,100 FFmpeg symbols (`av_*`, `ff_*`) while the app also loads NextLib's
  `libavcodec.so`. Android loads app libraries without `RTLD_GLOBAL`, so each library resolves
  against its own dependencies and the two should not cross. Unverified on a device; the engine
  contract test cannot see it.
- Memory on a 1 GB stick: 46 MB of code mapped (file backed) plus libVLC's own buffers. Not
  measured.
- A native crash in libVLC kills the process with no Java exception: PR6 (the crash marker) covers
  what can be learned from that.

## Decisions for the user

- Whether the GitHub APK carries libVLC. **Answered 2026-12-05 (T9):** every release, preview
  and Play build carries it in both release ABIs (`vlcBuild` in app/build.gradle.kts defaults to
  on for those tasks), universal and per-ABI alike, so the player's engine sheet offers VLC.
- F-Droid: left out (default), or built from source in the recipe. Still left out.
- Memory on the 32-bit TCL TV (TMP-8H4B: 2 GB, a 192 MB app limit): not measured yet, see the T9
  handoff. Until it is, Automatic never picks VLC there by itself (no known device entry), so VLC
  only runs on that TV when the viewer picks it in the engine sheet.

## Each channel (PR7, 2026-11-15)

| Channel | libVLC in it | Action |
| --- | --- | --- |
| GitHub APK (universal and per-ABI) | Yes (T9, 2026-12-05) | Built in by default for release tasks; link the libVLC source (libvlcjni 3.7.8, VLC 3.0.25) in the release notes |
| F-Droid | No | Leave out (the default). Building libVLC from source in the recipe is the only way in |
| Google Play | Yes (T9) | Met: 16 KB, no downloaded code, Data safety unchanged ([play.md](play.md)); the AAB gives one ABI per device |
| Amazon Appstore | Possible | Same build as Play's store file; most Fire TV sticks run 32-bit `armeabi-v7a`, which libVLC ships (unverified on a stick) |
| Obtainium, Uptodown, XDA | Follows the GitHub APK | Nothing of their own: they take the GitHub release |
| winget, AUR, desktop | Not applicable | The desktop plays with mpv (mediamp), no libVLC |
| Telegram's terms | Checked | The loopback hand-off stays on 127.0.0.1 with a token, nothing leaves the device, a chat that restricts saving is never served ([telegram-terms.md](../agents/telegram-terms.md)) |
