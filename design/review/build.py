#!/usr/bin/env python3
"""Builds design/review/index.html: every screenshot of what is new since the last release, with a status and a note on each.
Run from anywhere: python3 design/review/build.py  (needs git; images are linked, never copied or recompressed)."""
import html, json, os, subprocess
ROOT = subprocess.check_output(['git', 'rev-parse', '--show-toplevel'], text=True).strip()
os.chdir(ROOT)
TAG = 'v1.29.0'
EXT = ('.png', '.webp', '.jpg', '.jpeg')
about = {
    'save-space': ('Stream / Download while playing', 'The two storage modes, the one-time migration popup for old users and the "Make room" size popup, on phone, tablet, TV, desktop, light, large text and right to left.'),
    'sponsor': ('Support flow', 'The support sheet, code page and thank you on phone, tablet, TV and desktop, the first-run and finished-video places.'),
    'web-empty-states': ('Web empty states', 'The shared empty state (disc style, Clear search) on Search, Chats, Library, Downloads.'),
    'detail-rows': ('Detail page rows', 'The rows on a video page.'),
    'preview-pictures': ('Preview pictures', 'The seek bar preview card and the Preview pictures switch.'),
    'search-ux': ('Search', 'Search page changes.'),
    'tv-cover-size': ('TV cover size', 'Poster size on the TV Home.'),
    'ux-system': ('UX system', 'Shared parts.'),
    'chat-chrome-align': ('Chat header alignment', 'The chat page top bar.'),
    'tv-pages': ('TV Settings pages', 'Settings on the TV.'),
    'site-refresh': ('Website', 'The refreshed site.'),
    'play-store': ('Store screenshots', 'Play Store screens, phone, tablet, TV.'),
    'clay': ('Clay art', 'The toy clay pictures.'),
}
how = {
    'save-space': ['Settings row (all devices): Settings > Downloads and data (phone and tablet: Storage and downloads) > Playing videos, choose Stream or Download while playing.',
                   'Migration popup: shows once, after the update, only on an install that never picked a mode (old users). A fresh install is already on Stream and never sees it. To see it again: it cannot be forced from the UI.',
                   'Make room popup: appears at app start when recently played videos, pictures and unfinished downloads pass 10 percent of the device storage (between 1 and 10 GB). Same screen by hand: Settings > Downloads and data > Free up space.',
                   '"Not enough room" prompt: play a video larger than the free space, with Download while playing on: it offers "Switch to Stream and play".'],
    'sponsor': ['Settings > About > Support TMPlayer (the medal), and the Support row in Settings.',
                'After a finished video (one prompt per moment, never over playing video). Desktop: a Home card under Continue watching, and the Support notice when a notification is pressed.',
                'TV: Settings > About, Support: shows the code for a phone instead of opening an app. Buy Me a Coffee and Sponsor show the code or the browser, India shows UPI with the amount.',
                'The first-run support page is gone since the first-run cut.'],
    'preview-pictures': ['Settings > Playback > Preview pictures (the switch; on web and TV too).',
                         'In a playing video, phone: drag the seek bar. TV: show the controls and hold Left or Right on the bar. Desktop and web: hover or drag along the bar.'],
    'web-empty-states': ['Open the web app (web.tmplayer.org, or `pnpm -C webapp dev` locally). Search with nothing typed and a query with no results, Chats with nothing chosen, Library, Downloads when empty.',
                         'Preview page with every state: design/web-empty-states/index.html.'],
    'detail-rows': ['Tap any video card to open its page. The rows are the info lines under the poster (name, source, size, quality, copies).'],
    'search-ux': ['Search: phone and tablet bottom bar, TV top bar, desktop the search box. Type a name, or leave it empty.'],
    'tv-cover-size': ['TV Home: the posters rows. Size: the Cover size row in Settings (Compact, Normal, Large).'],
    'tv-pages': ['TV Settings: Settings from the top bar, then each page in the rail.'],
    'chat-chrome-align': ['Open any chat from Chats. The top bar over the video list.'],
    'ux-system': ['Shared parts used across screens, seen throughout the other groups.'],
    'site-refresh': ['tmplayer.org, or `pnpm -C site dev` then http://localhost:4321/ (every language at its own URL).'],
    'play-store': ['Not in the app: the pictures for the Play Store listing.'],
    'clay': ['The toy clay pictures used in empty states, the support thank you and the first-run art.'],
    'phone-device': ['Taken on the phone with the preview build `com.tmplayer.test` (installed beside your real TMPlayer, it never touches it).'],
    'tv-device': ['Taken on the Mi TV with the preview build `com.tmplayer.test`, driven with the remote keys over adb.'],
}
groups = []  # (id, title, text, [(path_from_page, caption)])
out = subprocess.check_output(['git', 'diff', '--name-status', '--diff-filter=AM', TAG, 'HEAD', '--', 'design'], text=True)
by = {}
for line in out.splitlines():
    _, p = line.split('\t', 1)
    if not p.lower().endswith(EXT) or p.startswith('design/review/'): continue
    parts = p.split('/')
    by.setdefault(parts[1], []).append(p)
order = ['save-space', 'sponsor', 'preview-pictures', 'web-empty-states', 'detail-rows', 'search-ux', 'tv-cover-size', 'tv-pages', 'chat-chrome-align', 'ux-system', 'site-refresh', 'play-store', 'clay']
for g in order + sorted(set(by) - set(order)):
    if g not in by: continue
    title, text = about.get(g, (g, ''))
    items = [('../' + p[len('design/'):], p[len('design/' + g) + 1:]) for p in sorted(by[g])]
    groups.append((g, title, text, items, how.get(g, [])))
def device(gid, title, text, base):
    pass
    global groups
    items = []
    for dp, _, fs in sorted(os.walk(base)):
        for f in sorted(fs):
            if f.lower().endswith(EXT): items.append(('../../' + os.path.join(dp, f), os.path.relpath(os.path.join(dp, f), base)))
    if items: groups.insert(0, (gid, title, text, items, how.get(gid, [])))
device('tv-device', 'On the Mi TV, the preview build', 'Real screenshots from the TV pass (the build before the first-run cut and the rename).', 'private/plans/tv-pass-3-2026-12-08')
device('phone-device', 'On the phone, the preview build', 'Real screenshots from the phone pass (the build before the first-run cut and the rename).', 'private/plans/phone-pass-3-2026-12-08')
missing = [
    {'what': 'First run: sign in, the chats question with the top chats pre-ticked, then Home. No Player, Notifications or Support steps.',
     'how': 'A fresh sign in shows it: tap your avatar > Add account and sign in (a QR code on the TV). For the chats question alone: Settings > Redo setup choices.'},
    {'what': 'The notification question, asked at the first download or the first finished video (Android 13 and newer, phone and tablet).',
     'how': 'Turn the permission off first: Android Settings > Apps > TMPlayer Test > Notifications, or `adb shell pm revoke com.tmplayer.test android.permission.POST_NOTIFICATIONS`. Then start a download from a video page, or finish a short video.'},
    {'what': 'TV only: "Show Continue watching on the TV home screen?" after the first finished video.',
     'how': 'On the TV, play a video and seek to the end with the remote. It asks once and never again.'},
    {'what': 'Settings, Playing videos row with the new names, on every device.',
     'how': 'Settings > Downloads and data (phone: Storage and downloads) > Playing videos.'},
]
data = [{'id': g, 'title': t, 'text': x, 'how': h, 'items': [{'src': s, 'cap': c} for s, c in it]} for g, t, x, it, h in groups]
page = open(os.path.join(ROOT, 'design/review/template.html'), encoding='utf-8').read()
page = page.replace('/*DATA*/null', json.dumps({'tag': TAG, 'groups': data, 'missing': missing}, ensure_ascii=False))
open(os.path.join(ROOT, 'design/review/index.html'), 'w', encoding='utf-8').write(page)
print(sum(len(g['items']) for g in data), 'screenshots in', len(data), 'groups')
