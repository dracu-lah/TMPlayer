# TMPlayer on LG and Samsung TVs

Two thin "hosted" wrappers around the TV build of the web player. Each package holds only a tiny
`index.html` (plain ES5, runs on Chromium 68) that checks the address answers and then opens it.
If it does not answer, the screen shows "Cannot reach TMPlayer" with Try again (OK retries, Back
closes the app). The words come from `core/src/commonMain/resources/i18n/en.json` at package time.

| Folder | What |
| --- | --- |
| `shell/index.html` | The template, filled in by `package.sh` |
| `webos/` | `appinfo.json` and the 80 and 130 px icons for LG webOS |
| `webos/service/` | LG's JS service `org.tmplayer.tv.service`: a 127.0.0.1 stream bridge (ES5 for Node 8, no dependencies), packed into the `.ipk` next to the app; `pnpm test:tv` tests it |
| `tizen/` | `config.xml` and the 512 px icon for Samsung Tizen (5.5 and later) |
| `package.sh` | Builds `out/TMPlayer-tv.ipk` and `out/TMPlayer-tv.wgt` |

## 1. Build the packages

Each release carries both, made for `https://web.tmplayer.org/` (`TMPlayer-<version>-lg-webos.ipk`
and `TMPlayer-<version>-samsung-tizen.wgt`). The site answers a TV's browser with the TV build,
deployed under `/tv/` (`webapp/functions/_middleware.ts`); `?tv=1` shows it on any browser, `?tv=0`
goes back.

To try a change before it is deployed, serve the TV build from this computer, in `webapp/`:

```sh
TV_BASE=/ pnpm build:tv                        # the TV build for the root, into dist-tv/ (again after every change)
TV_BASE=/ pnpm serve:tv                        # serves it on port 8092, leave it running
```

Fedora Workstation's firewall already lets other devices reach ports 1025 to 65535, 8092 among
them (`firewall-cmd --list-ports`). On a stricter setup: `sudo firewall-cmd --add-port=8092/tcp`.

The TV build is the same app made for the TVs' older engines (Chromium 68 on webOS 5, 79 on
webOS 6, 69 and up on Tizen 2020): code lowered to Chromium 68 with core-js, a classic Telegram
worker, mtcute's wasm lowered by Binaryen, CSS fallbacks from `legacy-css.ts`. It is opened over
plain http from this computer, which is not a secure context, so it runs without the Service
Worker and without `crypto.subtle` (the two-step password goes through `@noble/hashes` there).

Then, in `webapp/tv/`:

```sh
./package.sh                                   # https://web.tmplayer.org/
./package.sh http://YOUR-COMPUTER-IP:8092/        # this computer, for a build not yet deployed
```

The address is written into the package, so a new IP means a new package. `ares-package` is fetched
with `npx` into the npm cache, nothing is installed globally. Output goes to `webapp/tv/out/`
(ignored by git): `TMPlayer-tv.ipk` (LG), `TMPlayer-tv.wgt` (Samsung, unsigned), and `out/tizen/`
(the Samsung files as a folder, which is what you sign).

The TV and this computer must be on the same network. Test from the TV's browser first if unsure:
open `http://YOUR-COMPUTER-IP:8092/`.

## 2. LG webOS

**On the TV (once):**

1. Make an LG developer account at webostv.developer.lge.com and sign in on the TV (LG account).
2. Install **Developer Mode** from the LG Content Store and open it.
3. Sign in, switch **Dev Mode Status** on, switch **Key Server** on, and let the TV restart.
4. Open Developer Mode again. Note the TV's IP, and the **passphrase** shown under Key Server.

**On this computer.** `ares` is the webOS CLI, run through `npx` so nothing is installed globally.
Paste this function into the shell once:

```sh
ares() { local c="$1"; shift; npx --yes --package @webos-tools/cli "ares-$c" "$@"; }
```

```sh
ares setup-device --add tv --info "{'host':'TV_IP','port':'9922','username':'prisoner'}"
ares novacom --device tv --getkey              # asks for the passphrase from the TV screen
ares device-info --device tv                   # should print the TV's model
ares install --device tv webapp/tv/out/TMPlayer-tv.ipk
ares launch --device tv org.tmplayer.tv
```

TMPlayer now sits in the TV's app list. To remove it: `ares install --device tv --remove org.tmplayer.tv`.

**Renewing.** Developer Mode turns itself off after a while (the Developer Mode app shows the time
left). Open the app and press **Extend Session** before it runs out, or the apps stop launching.
Installed apps stay put after a renewal.

**Alternatives.**

- **webOS Dev Manager** (github.com/webosbrew/dev-manager-desktop, AppImage for Linux): add the TV
  with the same IP and passphrase, then install the `.ipk` with a click. Works on stock TVs in
  Developer Mode.
- **Homebrew Channel** is for rooted TVs only. It does not need the renewal, but rooting depends on
  the TV's firmware and is a bigger step. Only worth it if the session limit annoys you.

## 3. Samsung Tizen

**On the TV (once):** Smart Hub, **Apps**, press `1 2 3 4 5` on the remote, switch **Developer
mode** on, type your computer's own IP address (the computer you install from, on the same network) as the host PC IP, press OK, then restart the TV. Note the TV's IP.

**Recommended route: Tizen Studio command line tools on Linux.** It is Samsung's own toolchain, it
is the one that can make the certificate that Samsung TVs need, and it is updated with the TV
firmware. Recent TVs refuse a package signed with the sample certificate: it must be signed by a
Samsung **distributor certificate that contains your TV's DUID**. The Docker images
(`georift/install-jellyfin-tizen` is built for Jellyfin only; `vitalets/tizen-webos-sdk` is a
general SDK image) ship a sample certificate that only the older TVs and the emulator accept, and
they do not make a Samsung certificate for you (none was found that does), so you would need one from
Tizen Studio's Certificate Manager anyway. Apps2Samsung is a Windows tool and is not an option here.

1. Install Tizen Studio from developer.samsung.com/smarttv/develop/getting-started/setting-up-sdk/installing-tv-sdk.html
   (the Ubuntu/Linux `.bin`; needs a JDK 17 or newer and `libwebkit2gtk`). Run it with
   `--no-java-check` if the JDK check complains. Add `~/tizen-studio/tools` and
   `~/tizen-studio/tools/ide/bin` to `PATH` (that gives `sdb` and `tizen`).
2. In **Package Manager** (`~/tizen-studio/package-manager/package-manager.bin`) install
   **TV Extensions** and **Samsung Certificate Extension** (under Extension SDK).
3. Connect to the TV and read its DUID:
   ```sh
   sdb connect TV_IP
   sdb devices                                  # lists TV_IP:26101 with its model
   sdb -s TV_IP:26101 capability | grep -i duid
   ```
4. Make the certificate once, in the GUI (the certificate step has no supported command line):
   open `~/tizen-studio/ide/TizenStudio.sh`, **Tools, Certificate Manager**, **+**, choose
   **Samsung**, **TV**, make a new author certificate, sign in with a Samsung account when asked,
   pick the distributor privilege (Public), paste the TV's DUID, and finish. The profile is saved as,
   say, `TMPlayerTV`. A Samsung account is free; the certificate is valid for about a year, and a
   new TV means a new certificate (add its DUID).
5. Sign and install. Signing from the staging folder is the supported way (the `.wgt` file from
   `package.sh` is the same files, unsigned, for anyone who prefers to sign it some other way):
   ```sh
   cd webapp/tv
   tizen package -t wgt -s TMPlayerTV -o out/signed -- out/tizen
   tizen install -n out/signed/TMPlayer.wgt -t TV_IP:26101
   tizen run -p TMPlayerTV.TMPlayer -t TV_IP:26101
   ```
   Check the exact file name in `out/signed/`. An `install failed[118, -12]` or "Invalid certificate
   chain" means the certificate does not hold this TV's DUID; make it again with the right one.
   `install failed[118, -11]`, "Author certificate not match", means a copy signed with another
   certificate is already there: `tizen uninstall -p TMPlayerTV -t TV_IP:26101`, then install again.
6. TMPlayer appears under **Apps, Downloaded**. Developer mode and the host IP only matter while
   installing; the app keeps working after the TV restarts. Turn Developer mode off again if you like.

**Debugging on Samsung:** `sdb -s TV_IP:26101 shell 0 debug TMPlayerTV.TMPlayer` prints a port; open
`http://TV_IP:PORT` in Chromium to get the TV page's dev tools.

## The start check

`https://web.tmplayer.org/libav/check` (`webapp/public/check.html`, the TV build only) is for a TV
on which TMPlayer closes or crashes at start. It runs the parts of the start one at a time, 4 seconds
apart, each named on the screen before it begins: ask for a photo of the screen, or a video. If the
page dies, open it again: the first line says "Last time it stopped at step N" and nothing runs
until OK is pressed. It never connects to Telegram and sends nothing.

The address alone runs part 2 (steps 11 to 21: the loader, the styles, the fonts, the video element,
the app's scripts, the worker with its storage, then all of them at once; step 22 is the end).
`/libav/check?part=1` runs steps 1 to 10. A step's number never means two things.

Above the steps, "The app's last start" and the two lines under it show what the app's own starts left
in this browser (`src/ui/startMark.ts`): fixed words and yes or no, nothing is opened or written for
them. The first word is where the last start got to: `load` (the app's modules), `script`,
`language`, `shown` (the app is drawn under the loader), `drawn` (the app's first frame),
`routed` (the page to show is chosen, such as sign in), `painted` (the loader is gone and the page
drawn), `session` (the worker answered who is signed in), `connected` (the line to Telegram), `done`
(10 seconds after `painted`; anything else is a start that did not finish). "TV screen parts" are
`code` (the TV screen's script and style), `bar`, `keys` (the remote's handling) and `focus`. So ask
for the app to be opened first, until it fails, and for this page after it.
An app closed by hand within 10 seconds of `painted` also reads as unfinished: ask whether it crashed.

- Give people the `/libav/check` address. It holds a copy (the deploy job makes it) that every
  service worker the site has ever installed leaves to the network, so it opens on the first try.
  `/tv/check.html` is the same page, but a browser still holding a worker from before the check
  existed gets the app there.
- Step 9 (the service worker) says "skipped" when the browser already holds one, as it does once
  TMPlayer got that far before. To run it, clear the browser's data for the site first: that also
  signs out, so never ask this of someone who is signed in.
- On a computer's build over http there is no service worker, so step 9 is skipped there too.

## Notes

- Back (webOS key code 461, Tizen 10009) closes the app from the "Cannot reach" screen. Inside the
  hosted web app, Back is handled by the web app itself.
- The wrapper tells the web app which TV APIs answered and which keys registered (`#tvfacts=`,
  `src/tv/facts.ts`); a problem report carries it, with what the web app sees itself (whether
  `tizen` exists there). No model or firmware.
- The Samsung config's `connect-src` allows any https address, as the site's own policy does.
- On Samsung the wrapper registers the media, colour and digit keys before it opens the web app, and the
  web app registers them again itself (`samsungKeys` in `src/tv/index.tsx`), as the wrapper's
  request may not carry over to the hosted page.
- Back on the web app's Home, with the bar focused, asks whether to leave on Samsung and LG TVs.
- The Samsung config allows navigation to the address's host and a CSP for its origin. If a TV
  shows a black screen after the check passes, the first thing to try is `*` in the
  `tizen:allow-navigation` line of `tizen/config.xml`.
