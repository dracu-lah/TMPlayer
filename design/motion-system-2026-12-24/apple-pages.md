# Apple's design pages, one by one (ADG-1, 2026-12-24)

What https://developer.apple.com/design/ says about moving and reacting, and what TMPlayer does with it. "Today" is
the branch `press-1.29.12`. The pick that follows from it is in `motion-new.md`, the examples in `index.html`.

How it was read: the pages are built by script, so their own page data was fetched, all 158 pages of the Human
Interface Guidelines. Nine were read closely (marked). In the others only the sentences with a word about moving,
dragging, swiping, hovering, fading, bouncing or highlighting were looked at, not every paragraph. Own words, no quotes.

## What it changed

1. **Subtle is defined.** Apple's list for reduced motion is concrete: fades for moves, less scaling and zoom, fewer automatic
   repeats, the finger still tracked. Subtle follows it. Code: a focused tile takes its size at once, shimmer stands
   still, tabs fade also on strong devices, `Motion.heavy` goes.
2. **It leaves the way it came,** and grows from what was pressed. Code: pages, menus, popovers.
3. **Nothing locks.** A closing page can be caught again; no key is lost.
4. **Let go keeps the speed,** and where the throw is heading decides. Code: sheets, pages, player swipes.
5. **Large pictures do not flip in 100 ms** (ours, from Apple's advice on brightness). A fade wider than half the screen takes 160.
6. **Less for what happens all day.** Steps, typed keys and hover are the shortest.

Not taken: bounce after a throw (Apple allows a little; the user wants none), tilt and parallax on focus, depth, glass
effects that react to touch, springs of 400 to 500 ms, any Apple icon, font or picture.

**One difference left as it is.** For Apple reduced motion means gentler, not none. TMPlayer treats the system's switch as
Off (decided in round 1, "as today"). Android's switch does mean "none"; on iPhone, iPad, Mac and in a browser Subtle
would be nearer to what people ask for there. Suggestion only, not in the build tasks.

## The page itself, and the videos

| Section of developer.apple.com/design | What it holds | For us |
| --- | --- | --- |
| Human Interface Guidelines | 158 pages | below |
| Apple Design Resources, SF Symbols, Icon Composer, Pass Designer, Reality Composer Pro | templates and tools | not for us: Apple assets; not opened |
| Design videos | the talks below, from their transcripts, searched the same way | see table |
| Developer stories, Apple Design Awards | interviews, winners | not opened |

| Video | What it adds | Verdict |
| --- | --- | --- |
| [Designing Fluid Interfaces, 2018](https://developer.apple.com/videos/play/wwdc2018/803/) | Look for every delay; everything can be turned round; same path out as in; hint towards the end; give way at the edge; use the throw to find the end. Start with no overshoot, add some only after a throw. | **change**: rules 1, 5, 6, 8, 9; no overshoot even then |
| [Animate with springs, 2023](https://developer.apple.com/videos/play/wwdc2023/10158/) | A spring keeps place and speed without a break, a timed curve cannot; no bounce when unsure; never wait for the settling. | **change**: the curve is the spring; leaving parts give up input at once |
| [Enhance your UI animations and transitions, 2024](https://developer.apple.com/videos/play/wwdc2024/10145/) | A page zooms out of its cell and back, and can be grabbed at any time. | **change**: Deeper, as a cheap clip rather than a stretched picture |
| [Design considerations for vision and motion, 2023](https://developer.apple.com/videos/play/wwdc2023/10078/) | Large moving things unsettle; ease from dark to bright; no slow swinging. | **change**: large fades; loader drift at Full only |
| [Mastering the Living Room With tvOS, 2019](https://developer.apple.com/videos/play/wwdc2019/211/) | Too many animations fight for attention; start none until the item rests in the middle; avoid costly group fades. | keep: one thing leads; carousel waits |
| [Designing Audio-Haptic Experiences, 2019](https://developer.apple.com/videos/play/wwdc2019/810/) | Clear cause, same instant, only where it helps. | **change**: the vibration rule |
| [The Life of a Button, 2018](https://developer.apple.com/videos/play/wwdc2018/804/) | Light on touch, sliding off cancels, a fast tap should still be seen. | keep: a short press plays in full |
| [Get to know the new design system, 2025](https://developer.apple.com/videos/play/wwdc2025/356/) | An action sheet springs from the control that opened it. | **change** for the origin; not for us: the glass |
| [Principles of great design, 2026](https://developer.apple.com/videos/play/wwdc2026/250/) | Consistent behaviour; easy undo; quick, natural answers. | keep |
| [Meet Liquid Glass](https://developer.apple.com/videos/play/wwdc2025/219/), [iPadOS pointer, 2020](https://developer.apple.com/videos/play/wwdc2020/10640/), [Elevate the design of your iPad app](https://developer.apple.com/videos/play/wwdc2025/208/), [Design foundations](https://developer.apple.com/videos/play/wwdc2025/359/), [Navigation design for iOS, 2022](https://developer.apple.com/videos/play/wwdc2022/10001/), two app icon talks | Fetched, not read. | IX-1 may read the pointer talk. [Design for touch on Mac](https://developer.apple.com/videos/play/tech-talks/111456/): no transcript found |

The video list holds about 170 more talks; they were seen as titles only.

## Google's pages beside it

| Page | What it adds | Verdict |
| --- | --- | --- |
| [Android TV focus system](https://developer.android.com/design/ui/tv/guides/styles/focus-system) | Scale steps 1.025, 1.05, 1.1; outline, glow or colour; pressed until the key is let go. | keep: 1.04 and 1.08 lie between; no outline (locked) |
| [Android TV tabs](https://developer.android.com/design/ui/tv/guides/components/tabs) | The content slides the way the tab moved. | keep: Beside |
| [Navigation on TV](https://developer.android.com/design/ui/tv/guides/foundations/navigation-on-tv) | Back is predictable, never gated. No TV page on motion was found. | keep |
| [Predictive back](https://developer.android.com/design/ui/mobile/guides/patterns/predictive-back) | The page shrinks to 90 per cent under the gesture; letting go early returns it. | keep the gesture; its end closes into the card |
| [Material motion for Views](https://github.com/material-components/material-components-android/blob/master/docs/theming/Motion.md) | Six springs by size: small fast, part default, whole screen slow; place 0.9, colour 1. Longer for larger. | **change**: size picks the length; not the six springs (see the pick) |
| [m3.material.io](https://m3.material.io/styles/motion/overview/specs) | Built by script, came back empty; the same figures were taken from the library page above. | |
| [Compose animation specs](https://developer.android.com/develop/ui/compose/animation/customize) | A spring keeps speed when its target changes, a tween does not; no bounce is the default. | **change**: springs wherever a finger can be |

## Human Interface Guidelines, pages with something for us

### Getting started

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Design principles](https://developer.apple.com/design/human-interface-guidelines/design-principles) | Natural moves ease a change; things stay where people expect them; care in every value. | About 70 loose timings outside `Motion.kt`. | **change** | The reason for one list and a guard test. |
| [Designing for iOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-ios) | Reach by swiping back; few controls; use the finger. | Predictive Back on Android. | keep | Same shared parts; not tried on a real iPhone. |
| [Designing for iPadOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-ipados) | Large picture, few full-screen changes, any input. | Two panes. | keep | Detail beside the list is Beside, not Deeper. |
| [Designing for macOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-macos) | Smooth change between active and inactive windows. | Desktop app. | keep | 24 dp for tabs, not whole pages. |
| [Designing for tvOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-tvos) (read closely) | Focus gently lights and enlarges as people move; animation is subtle and fluid; pictures reach the edges. | The same, with measured glides. | keep | We do not take the tilt of the focused picture: it costs frames on a 1 GB TV and is Apple's look. |

### Foundations

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility) (read closely) | With reduced motion on: fewer automatic and repeated moves (zoom, scale, edges of the view), tighter springs with no bounce, let animation follow the finger, no depth moves, sideways and upward moves become fades, no blurring in and out. Every gesture has another way. Go easy on parts that vanish by a timer. | Subtle on the branch still grows focused tiles, keeps moving shimmer and the slide between tabs on strong devices (`Motion.heavy`). | **change** | This is now the definition of Subtle: fades only, finger still tracked, size at once, still shimmer. `Motion.heavy` goes. The controls that hide by a timer: note for IX-1 (never while a reader, finger, pointer or focus is on them). |
| [Color](https://developer.apple.com/design/human-interface-guidelines/color) | On TV light growth and quick answers show what can be pressed; no bright flashing things on black. | Dark ground, soft fades. | keep | Large fades 160, never 100. |
| [Immersive experiences](https://developer.apple.com/design/human-interface-guidelines/immersive-experiences) | Headset; fades between worlds. | none | not for us | Same thought as our large fades. |
| [Layout](https://developer.apple.com/design/human-interface-guidelines/layout) | Order by importance; nothing hides behind the bars; leave room for hover and focus. | `Tokens.kt`. | keep | Look, not motion. |
| [Materials](https://developer.apple.com/design/human-interface-guidelines/materials) | Glass is for bars and controls, not for content, sliders and switches excepted while touched. | Glass only at Full, never on a TV. | keep | Look stays. No blur is ever animated. |
| [Motion](https://developer.apple.com/design/human-interface-guidelines/motion) (read closely) | Motion needs a purpose, stays short and exact, is optional, follows the gesture, can be cut short, and is best left out of things done all day. A thing pulled down from the top is not dismissed sideways. Moving something that says nothing by moving: fade it instead. No long swinging near one swing in 5 seconds. | Short already. But a closing page ignores the finger (`SlideUpPage.kt:378`, `:408`), a TV menu rises and then cuts, a page always comes from below whatever was pressed. | **change** | Rules 1, 2, 5, 6, 8. One length per role, leaving the way it came, nothing locks. |
| [Right to left](https://developer.apple.com/design/human-interface-guidelines/right-to-left) | Turn round what shows a direction. | `arrive`, `glide` mirrored. | keep | Rule 5. |
| [SF Symbols](https://developer.apple.com/design/human-interface-guidelines/sf-symbols) | Icon effects tell of an action or a state: replace, pulse while working, bounce once. | `SwapIcon`, `StarIcon`; star pops hard (`BrowseScreen.kt:3388`, damping 0.4). | **change** | Swap from 0.6 without overshoot. We use no Apple icons. |

### Patterns

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Drag and drop](https://developer.apple.com/design/human-interface-guidelines/drag-and-drop) | Lift, follow, show where it may land, fly back if refused. | Order of Home rows. | **change** | A lifted row follows one to one; others use Room; LetGo at the end. |
| [Feedback](https://developer.apple.com/design/human-interface-guidelines/feedback) (read closely) | The louder the news, the stronger the signal; say it in more than one way; put status beside its thing. | Toasts, inline status. | keep | Rule 12. A success needs no show: the two overshooting icons go. |
| [Going full screen](https://developer.apple.com/design/human-interface-guidelines/going-full-screen) | Changing to full screen keeps the interface in place and is not jarring; hidden controls come back by a familiar touch or pointer move. | Controls fade; rotation is seamless. | keep | Mini player to full screen becomes LetGo and Deeper, from the same bounds. |
| [Launching](https://developer.apple.com/design/human-interface-guidelines/launching) | The launch screen looks like the first screen; no flash between them; take people back to where they were. | `BrandLoader` leaves in 420 ms (`BrandLoader.kt:184`). | **change** | Large part, leaving: Medium 220. |
| [Loading](https://developer.apple.com/design/human-interface-guidelines/loading) (read closely) | Show something at once, let people go on meanwhile, tell how long when known. | Cache first, skeleton second, words after 3 s. | keep | Same order. Skeleton to content is one large fade. |
| [Modality](https://developer.apple.com/design/human-interface-guidelines/modality) | Only when needed; an obvious way out. | Dialogs, sheets. | keep | Rule 7: never two large moves. |
| [Offering help](https://developer.apple.com/design/human-interface-guidelines/offering-help) | Show a new gesture by a small animation rather than words. | `Tips.kt`. | keep | Tips are Small. |
| [Playing haptics](https://developer.apple.com/design/human-interface-guidelines/playing-haptics) (read closely) | Use a pattern for one meaning, tie it to its cause, match it to what is seen, sparingly, and let people turn it off. | One call in the app today. | **change** | One helper, four moments (user's choice), same frame as the picture, phones only. |
| [Playing video](https://developer.apple.com/design/human-interface-guidelines/playing-video) | Go from black straight into the video, no intro animation; overlays on video are short and quiet; an interactive one waits half a second after pausing. | Loader with a slow drift of 12 s and a 600 ms fade (`PlayerLoader.kt:564`). | **change** | Loader fades take Long 300 at most; the drift only at Full. The card after an episode comes as Part. |
| [Undo and redo](https://developer.apple.com/design/human-interface-guidelines/undo-and-redo) | Show what was undone. | Undo toast and undo seek. | keep | The thing that comes back uses Room. |

### Components / Content

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Charts](https://developer.apple.com/design/human-interface-guidelines/charts) | Animate changed data, but also say it. | `StorageDonut`. | keep | Its drawing-in is Long at most; numbers are there at once. |

### Components / Layout and organization

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Collections](https://developer.apple.com/design/human-interface-guidelines/collections) | Animation helps when items are added, removed or moved. Leave room for the grown focus. | `joinMotion`, `animateItem`. | keep | Role Room; on TV only whole lines. |
| [Lists and tables](https://developer.apple.com/design/human-interface-guidelines/lists-and-tables) | A row that leads on stays lit; a row of options lights briefly and gets its mark. TV rows grow a little. | Rows sink on TV, ripple on touch. | keep | Full-width rows never grow (they would leave the safe area). |
| [Lockups](https://developer.apple.com/design/human-interface-guidelines/lockups) | Parts of a card move together on focus. | Card with its words. | keep | Picture and words are one layer. |
| [Split views](https://developer.apple.com/design/human-interface-guidelines/split-views) | The chosen row stays lit while its detail shows. | Settings and desktop panes. | keep | Detail changes are Beside. |

### Components / Menus and actions

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Buttons](https://developer.apple.com/design/human-interface-guidelines/buttons) | A button always has a pressed look; one stands out; a slow action shows its progress in the button. | Press parts everywhere since the press branch, busy face. | keep | Down 100, up 160. |
| [Context menus](https://developer.apple.com/design/human-interface-guidelines/context-menus) | The held thing stays in sight and the menu comes out of it, the rest dims; right click and hold are the same menu; also reachable another way. | Hold menus rise from the middle. | **change** | Small, from the owner's edge; right click on desktop and web opens the same menu. |
| [Edit menus](https://developer.apple.com/design/human-interface-guidelines/edit-menus) | The menu comes where the text is held. | The system's. | keep | Untouched. |
| [Menus](https://developer.apple.com/design/human-interface-guidelines/menus) | Known order, icons where they help, few levels. | `TvMenu`, `ChoicePopover`. | **change** | Grows from its owner and leaves quicker. Contents stay as they are. |
| [Pull-down buttons](https://developer.apple.com/design/human-interface-guidelines/pull-down-buttons) | Its menu opens at the button; holding a button can open one too. | Sort and More menus. | **change** | Same as menus. |
| [Toolbars](https://developer.apple.com/design/human-interface-guidelines/toolbars) | A large title becomes a small one while scrolling. | `CollapsingTopBar`. | keep | Follows the scroll one to one; only its colour fades. |

### Components / Navigation and search

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Search fields](https://developer.apple.com/design/human-interface-guidelines/search-fields) | A search button may grow into the field. | Search is its own tab. | keep | No growing field: look stays. |
| [Sidebars](https://developer.apple.com/design/human-interface-guidelines/sidebars) | Can be shown and hidden, by an edge swipe or a button. | Tablet and desktop rail. | keep | Its highlight is the same role as the bar's. |
| [Tab bars](https://developer.apple.com/design/human-interface-guidelines/tab-bars) | On TV the chosen tab stands out more with focus, long bars fade at their ends, the bar can scroll away with the page. | `TabHighlight`: the fill travels and the user likes it. | keep | Stays, front edge 100, back edge 220. One fill for focus and place. |

### Components / Presentation

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Page controls](https://developer.apple.com/design/human-interface-guidelines/page-controls) | Dots show the place; while scrubbing, pages change without animation, a tap animates. | `CarouselDots`. | keep | Already so: a press animates, dragging follows. |
| [Panels](https://developer.apple.com/design/human-interface-guidelines/panels) | Dark heads-up panels suit video. | Player notices. | keep | Look stays. |
| [Popovers](https://developer.apple.com/design/human-interface-guidelines/popovers) | Points at its owner, one at a time, closes by a click beside it; a change of size is animated. | `ChoicePopover`. | **change** | Same as menus; size changes use Room on touch and desktop. |
| [Scroll views](https://developer.apple.com/design/human-interface-guidelines/scroll-views) | Keep the elastic end people expect; no scroll inside a scroll of the same direction; paging lets one page rest. | The platform's own scrolling. | keep | Never replace the platform's scrolling. |
| [Sheets](https://developer.apple.com/design/human-interface-guidelines/sheets) | Has a grabber when it can be resized, can be pulled down to close, asks first if work would be lost. One sheet at a time. | Material's sheet on phones; our own panels. | **change** | Part for ours; the side panel of the player can be pushed away by a finger; never a second one on top. |

### Components / Selection and input

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Segmented controls](https://developer.apple.com/design/human-interface-guidelines/segmented-controls) | A choice of near things; one is chosen. | `ChipSlider`, `TmFilterChip`. | keep | Same pill move as the tab bar. |
| [Sliders](https://developer.apple.com/design/human-interface-guidelines/sliders) | Live result while sliding; do not make a volume slider of your own on phones; ticks where values count. | Seek bar, volume and light rails. | **change** | The thumb is the finger; vibration at the ends; colour fades. |
| [Toggles](https://developer.apple.com/design/human-interface-guidelines/toggles) | Colour is not the only sign of on and off. | `TmSwitch`, `PillSwitch`, `TmCheckbox`. | keep | Knob is a Short Highlight; fades at Subtle. |

### Components / Status

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Progress indicators](https://developer.apple.com/design/human-interface-guidelines/progress-indicators) | Do not swap a spinner for a bar; keep it moving; put it where the content will be. A pull to refresh shows by itself. | Spinner drawn off the main thread on Android, bars move evenly. | keep | Loops are excepted from the roles by name. |

### Components / System experiences

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Controls](https://developer.apple.com/design/human-interface-guidelines/controls) | System controls animate between on and off. | none | not for us | Drawn by the system. |
| [Live Activities](https://developer.apple.com/design/human-interface-guidelines/live-activities) | System moves, two seconds at most. | none | not for us | None. |
| [Notifications](https://developer.apple.com/design/human-interface-guidelines/notifications) | Animations there must be able to be cut short. | System notifications. | not for us | Drawn by the system. |
| [Top Shelf](https://developer.apple.com/design/human-interface-guidelines/top-shelf) | Moving previews on Apple's home screen. | none | not for us | No Apple TV app. |
| [Widgets](https://developer.apple.com/design/human-interface-guidelines/widgets) | Changes may animate up to two seconds, by the system. | Android widget. | not for us | Drawn by the launcher. |

### Inputs

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Digital Crown](https://developer.apple.com/design/human-interface-guidelines/digital-crown) | Watch: clicks match the moves. | none | not for us | Same rule as our vibration. |
| [Eyes](https://developer.apple.com/design/human-interface-guidelines/eyes) | Hover by looking; gentle, never harsh. | none | not for us | Headset only. |
| [Focus and selection](https://developer.apple.com/design/human-interface-guidelines/focus-and-selection) (read closely) | Focus never moves by itself, except when its item is gone. On TV a focused item stands out by coming forward, light and movement; choosing it answers at once; five states look different. Room is kept for the grown size. Full screen content shows no focus. | Growth, a lighter ground, sink on OK; focus final on the first frame. | keep | Ours agrees. Growth now has one length (100 ms) both ways. |
| [Gestures](https://developer.apple.com/design/human-interface-guidelines/gestures) (read closely) | Answer while the gesture runs and hint at its result; say when a gesture does nothing here; custom ones are extra, never the only way; stay clear of the system's edges. A Mac now has touch as well: same layout, larger hit areas. | Sheets and pages follow the finger; the throw's speed is not used on closing (`SlideUpPage.kt:437`). | **change** | Role LetGo: speed kept, the end chosen by where the throw is heading. Swipes in the player give way at their end instead of stopping dead. |
| [Keyboards](https://developer.apple.com/design/human-interface-guidelines/keyboards) | Standard shortcuts, full keyboard use. | `PageKeys.kt`. | keep | What a key does is never animated for its own sake. |
| [Pointing devices](https://developer.apple.com/design/human-interface-guidelines/pointing-devices) | The pointer brings back hidden controls; hover may light, lift or enlarge, small for large things; right click for more. | Cards grow in the browser; desktop partly. | **change** | Mouse on a card: 1.03 in 100 ms, Play and More fade in (user's choice). Only with a real pointer. |
| [Remotes](https://developer.apple.com/design/human-interface-guidelines/remotes) (read closely) | Focus moves the way the finger went; Back goes to the parent; standard keys keep their meaning; show what a gesture will do. | `docs/agents/tv-keys.md`. | keep | New gestures on the remote: none. |

### Technologies

| Page | What it says about moving and reacting | TMPlayer today | Verdict | Why, or what follows |
| --- | --- | --- | --- | --- |
| [Always On](https://developer.apple.com/design/human-interface-guidelines/always-on) | Motion comes to rest gently, it is not stopped dead. | none | keep | The carousel finishes its turn when it pauses. |

## Pages with nothing for our moves

- **Getting started**: [Designing for visionOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-visionos): only words on dragging, sensors, data or the look; nothing for our roles. [Designing for watchOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-watchos): only words on dragging, sensors, data or the look; nothing for our roles. [Designing for games](https://developer.apple.com/design/human-interface-guidelines/designing-for-games): Games. [Designing for iPhone Duo](https://developer.apple.com/design/human-interface-guidelines/designing-for-iphone-duo): no word on motion.
- **Foundations**: [App icons](https://developer.apple.com/design/human-interface-guidelines/app-icons): only words on dragging, sensors, data or the look; nothing for our roles. [Branding](https://developer.apple.com/design/human-interface-guidelines/branding): only words on dragging, sensors, data or the look; nothing for our roles. [Dark Mode](https://developer.apple.com/design/human-interface-guidelines/dark-mode): no word on motion. [Icons](https://developer.apple.com/design/human-interface-guidelines/icons): only words on dragging, sensors, data or the look; nothing for our roles. [Images](https://developer.apple.com/design/human-interface-guidelines/images): only words on dragging, sensors, data or the look; nothing for our roles. [Inclusion](https://developer.apple.com/design/human-interface-guidelines/inclusion): no word on motion. [Privacy](https://developer.apple.com/design/human-interface-guidelines/privacy): only words on dragging, sensors, data or the look; nothing for our roles. [Spatial layout](https://developer.apple.com/design/human-interface-guidelines/spatial-layout): only words on dragging, sensors, data or the look; nothing for our roles. [Typography](https://developer.apple.com/design/human-interface-guidelines/typography): no word on motion. [Writing](https://developer.apple.com/design/human-interface-guidelines/writing): no word on motion.
- **Patterns**: [Charting data](https://developer.apple.com/design/human-interface-guidelines/charting-data): only words on dragging, sensors, data or the look; nothing for our roles. [Collaboration and sharing](https://developer.apple.com/design/human-interface-guidelines/collaboration-and-sharing): only words on dragging, sensors, data or the look; nothing for our roles. [Entering data](https://developer.apple.com/design/human-interface-guidelines/entering-data): only words on dragging, sensors, data or the look; nothing for our roles. [File management](https://developer.apple.com/design/human-interface-guidelines/file-management): only words on dragging, sensors, data or the look; nothing for our roles. [Live-viewing apps](https://developer.apple.com/design/human-interface-guidelines/live-viewing-apps): only words on dragging, sensors, data or the look; nothing for our roles. [Managing accounts](https://developer.apple.com/design/human-interface-guidelines/managing-accounts): no word on motion. [Managing notifications](https://developer.apple.com/design/human-interface-guidelines/managing-notifications): only words on dragging, sensors, data or the look; nothing for our roles. [Multitasking](https://developer.apple.com/design/human-interface-guidelines/multitasking): only words on dragging, sensors, data or the look; nothing for our roles. [Onboarding](https://developer.apple.com/design/human-interface-guidelines/onboarding): no word on motion. [Playing audio](https://developer.apple.com/design/human-interface-guidelines/playing-audio): only words on dragging, sensors, data or the look; nothing for our roles. [Printing](https://developer.apple.com/design/human-interface-guidelines/printing): only words on dragging, sensors, data or the look; nothing for our roles. [Ratings and reviews](https://developer.apple.com/design/human-interface-guidelines/ratings-and-reviews): no word on motion. [Searching](https://developer.apple.com/design/human-interface-guidelines/searching): no word on motion. [Settings](https://developer.apple.com/design/human-interface-guidelines/settings): no word on motion. [Workouts](https://developer.apple.com/design/human-interface-guidelines/workouts): only words on dragging, sensors, data or the look; nothing for our roles.
- **Components / Content**: [Image views](https://developer.apple.com/design/human-interface-guidelines/image-views): only words on dragging, sensors, data or the look; nothing for our roles. [Text views](https://developer.apple.com/design/human-interface-guidelines/text-views): no word on motion. [Web views](https://developer.apple.com/design/human-interface-guidelines/web-views): no word on motion.
- **Components / Layout and organization**: [Boxes](https://developer.apple.com/design/human-interface-guidelines/boxes): no word on motion. [Column views](https://developer.apple.com/design/human-interface-guidelines/column-views): no word on motion. [Disclosure controls](https://developer.apple.com/design/human-interface-guidelines/disclosure-controls): no word on motion. [Labels](https://developer.apple.com/design/human-interface-guidelines/labels): no word on motion. [Outline views](https://developer.apple.com/design/human-interface-guidelines/outline-views): no word on motion. [Tab views](https://developer.apple.com/design/human-interface-guidelines/tab-views): no word on motion.
- **Components / Menus and actions**: [Activity views](https://developer.apple.com/design/human-interface-guidelines/activity-views): no word on motion. [Dock menus](https://developer.apple.com/design/human-interface-guidelines/dock-menus): only words on dragging, sensors, data or the look; nothing for our roles. [Home Screen quick actions](https://developer.apple.com/design/human-interface-guidelines/home-screen-quick-actions): only words on dragging, sensors, data or the look; nothing for our roles. [Ornaments](https://developer.apple.com/design/human-interface-guidelines/ornaments): only words on dragging, sensors, data or the look; nothing for our roles. [Pop-up buttons](https://developer.apple.com/design/human-interface-guidelines/pop-up-buttons): no word on motion. [The menu bar](https://developer.apple.com/design/human-interface-guidelines/the-menu-bar): only words on dragging, sensors, data or the look; nothing for our roles.
- **Components / Navigation and search**: [Path controls](https://developer.apple.com/design/human-interface-guidelines/path-controls): only words on dragging, sensors, data or the look; nothing for our roles. [Token fields](https://developer.apple.com/design/human-interface-guidelines/token-fields): only words on dragging, sensors, data or the look; nothing for our roles.
- **Components / Presentation**: [Action sheets](https://developer.apple.com/design/human-interface-guidelines/action-sheets): no word on motion. [Alerts](https://developer.apple.com/design/human-interface-guidelines/alerts): no word on motion. [Windows](https://developer.apple.com/design/human-interface-guidelines/windows): only words on dragging, sensors, data or the look; nothing for our roles.
- **Components / Selection and input**: [Color wells](https://developer.apple.com/design/human-interface-guidelines/color-wells): only words on dragging, sensors, data or the look; nothing for our roles. [Combo boxes](https://developer.apple.com/design/human-interface-guidelines/combo-boxes): no word on motion. [Digit entry views](https://developer.apple.com/design/human-interface-guidelines/digit-entry-views): no word on motion. [Image wells](https://developer.apple.com/design/human-interface-guidelines/image-wells): only words on dragging, sensors, data or the look; nothing for our roles. [Pickers](https://developer.apple.com/design/human-interface-guidelines/pickers): no word on motion. [Steppers](https://developer.apple.com/design/human-interface-guidelines/steppers): no word on motion. [Text fields](https://developer.apple.com/design/human-interface-guidelines/text-fields): no word on motion. [Virtual keyboards](https://developer.apple.com/design/human-interface-guidelines/virtual-keyboards): no word on motion.
- **Components / Status**: [Activity rings](https://developer.apple.com/design/human-interface-guidelines/activity-rings): no word on motion. [Gauges](https://developer.apple.com/design/human-interface-guidelines/gauges): no word on motion. [Rating indicators](https://developer.apple.com/design/human-interface-guidelines/rating-indicators): no word on motion.
- **Components / System experiences**: [App Shortcuts](https://developer.apple.com/design/human-interface-guidelines/app-shortcuts): no word on motion. [Complications](https://developer.apple.com/design/human-interface-guidelines/complications): only words on dragging, sensors, data or the look; nothing for our roles. [Snippets](https://developer.apple.com/design/human-interface-guidelines/snippets): no word on motion. [Status bars](https://developer.apple.com/design/human-interface-guidelines/status-bars): no word on motion. [Watch faces](https://developer.apple.com/design/human-interface-guidelines/watch-faces): only words on dragging, sensors, data or the look; nothing for our roles.
- **Inputs**: [Action button](https://developer.apple.com/design/human-interface-guidelines/action-button): iPhone button. [Apple Pencil and Scribble](https://developer.apple.com/design/human-interface-guidelines/apple-pencil-and-scribble): Pencil. [Camera Control](https://developer.apple.com/design/human-interface-guidelines/camera-control): iPhone camera button. [Game controls](https://developer.apple.com/design/human-interface-guidelines/game-controls): only words on dragging, sensors, data or the look; nothing for our roles. [Gyroscope and accelerometer](https://developer.apple.com/design/human-interface-guidelines/gyro-and-accelerometer): Sensors, not animation. [Nearby interactions](https://developer.apple.com/design/human-interface-guidelines/nearby-interactions): Sensors, not animation.
- **Technologies**: [AirPlay](https://developer.apple.com/design/human-interface-guidelines/airplay): no word on motion. [App Clips](https://developer.apple.com/design/human-interface-guidelines/app-clips): only words on dragging, sensors, data or the look; nothing for our roles. [Apple In-App Purchase](https://developer.apple.com/design/human-interface-guidelines/apple-in-app-purchase): only words on dragging, sensors, data or the look; nothing for our roles. [Apple Pay](https://developer.apple.com/design/human-interface-guidelines/apple-pay): only words on dragging, sensors, data or the look; nothing for our roles. [Augmented reality](https://developer.apple.com/design/human-interface-guidelines/augmented-reality): only words on dragging, sensors, data or the look; nothing for our roles. [CareKit](https://developer.apple.com/design/human-interface-guidelines/carekit): only words on dragging, sensors, data or the look; nothing for our roles. [CarPlay](https://developer.apple.com/design/human-interface-guidelines/carplay): only words on dragging, sensors, data or the look; nothing for our roles. [Game Center](https://developer.apple.com/design/human-interface-guidelines/game-center): only words on dragging, sensors, data or the look; nothing for our roles. [Generative AI](https://developer.apple.com/design/human-interface-guidelines/generative-ai): only words on dragging, sensors, data or the look; nothing for our roles. [HealthKit](https://developer.apple.com/design/human-interface-guidelines/healthkit): no word on motion. [HomeKit](https://developer.apple.com/design/human-interface-guidelines/homekit): only words on dragging, sensors, data or the look; nothing for our roles. [iCloud](https://developer.apple.com/design/human-interface-guidelines/icloud): no word on motion. [ID Verifier](https://developer.apple.com/design/human-interface-guidelines/id-verifier): no word on motion. [iMessage apps and stickers](https://developer.apple.com/design/human-interface-guidelines/imessage-apps-and-stickers): only words on dragging, sensors, data or the look; nothing for our roles. [Live Photos](https://developer.apple.com/design/human-interface-guidelines/live-photos): only words on dragging, sensors, data or the look; nothing for our roles. [Mac Catalyst](https://developer.apple.com/design/human-interface-guidelines/mac-catalyst): only words on dragging, sensors, data or the look; nothing for our roles. [Machine learning](https://developer.apple.com/design/human-interface-guidelines/machine-learning): only words on dragging, sensors, data or the look; nothing for our roles. [Maps](https://developer.apple.com/design/human-interface-guidelines/maps): only words on dragging, sensors, data or the look; nothing for our roles. [NFC](https://developer.apple.com/design/human-interface-guidelines/nfc): no word on motion. [Photo editing](https://developer.apple.com/design/human-interface-guidelines/photo-editing): no word on motion. [ResearchKit](https://developer.apple.com/design/human-interface-guidelines/researchkit): only words on dragging, sensors, data or the look; nothing for our roles. [SharePlay](https://developer.apple.com/design/human-interface-guidelines/shareplay): only words on dragging, sensors, data or the look; nothing for our roles. [ShazamKit](https://developer.apple.com/design/human-interface-guidelines/shazamkit): no word on motion. [Sign in with Apple](https://developer.apple.com/design/human-interface-guidelines/sign-in-with-apple): no word on motion. [Siri](https://developer.apple.com/design/human-interface-guidelines/siri): only words on dragging, sensors, data or the look; nothing for our roles. [Tap to Pay on iPhone](https://developer.apple.com/design/human-interface-guidelines/tap-to-pay-on-iphone): only words on dragging, sensors, data or the look; nothing for our roles. [VoiceOver](https://developer.apple.com/design/human-interface-guidelines/voiceover): no word on motion. [Wallet](https://developer.apple.com/design/human-interface-guidelines/wallet): only words on dragging, sensors, data or the look; nothing for our roles.
