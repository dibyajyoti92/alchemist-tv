# Home Extras Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Now Playing card in the hero spot, green live dots on switch-row pills of HDMI devices that are on, and an
in-Home ambient idle screen.

**Architecture:** Pure rules (session choice, button set, dot rule, overlay drift) in Android-free classes tested on the
JVM. A `NowPlayingWatcher` wraps `MediaSessionManager` behind an empty `MediaListener` notification listener and hands
`MainActivity` a snapshot; `MainActivity` shows it in a block that takes the greeting's place (the same pattern the
parked Spotlight hero used). Live dots ride on the switch row's existing input state and callback. Ambient mode fades
Home's views and shows an overlay over the still-rotating wallpaper.

**Tech Stack:** Java 17, Android SDK (minSdk 26, device API 30), `android.media.session`, `android.media.tv`,
JUnit 4.

**Spec:** `docs/superpowers/specs/2026-10-25-home-extras-design.md`

## Global Constraints

- Work on branch `home-extras` cut from `alchemist-tv`; commits `Launcher: …`, ending with the session's
  `Co-Authored-By` line. No new dependencies; no new `<uses-permission>`.
- New strings in `res/values/strings.xml` only, `translatable="false"`, English.
- Every view id added to `res/layout/activity_main.xml` is added with the same tag to `res/layout-iw/activity_main.xml`
  (`tests/test_hebrew_resources.py`); Hebrew margins mirror (`marginEnd` for `marginStart`).
- Live-dot green `#34C759` (the Wi-Fi pill's online colour). Ambient: fade out 600 ms, back 300 ms, extra dim 35 %
  black, overlay drifts every minute. Idle delay **5** minutes (`home_idle_clock_minutes` in this fork's
  `config.xml`); new fork key `home_idle_ambient` **true** in `config.xml`.
- Listener component: `com.gathin.tvhome/com.gathin.tvhome.MediaListener`, enabled once with
  `cmd notification allow_listener <component>`.
- After every task: `cd launcher && ./gradlew --no-daemon -q testReleaseUnitTest` (JAVA_HOME
  `/opt/homebrew/opt/openjdk@17`, ANDROID_HOME `/opt/homebrew/share/android-commandlinetools`) and
  `tools/venv/bin/python -m unittest discover -s tests`; tasks that touch resources or `MainActivity` also run
  `lintRelease` (0 errors).
- TV commands go through `tools/tv.py` (`TV_HOST=192.168.1.6`), not the adb server (it exits mid-command here).
  A hold-OK cannot be simulated; menu checks need the owner.

## Review Focus

1. **A paused session that never stops** (Spotify paused hours ago) — per the spec the card shows while the app keeps
   a paused session, but a playing session anywhere must always win over it. → Task 1 test `playingBeatsPaused`;
   owner judges in Task 5 whether a long-paused card is acceptable.
2. **No listener permission** — the launcher must start and run normally, just without the card. → Task 3 step
   "SecurityException is caught"; Task 5 check before enabling the listener.
3. **The first key that wakes ambient mode** — it must not also move focus, open an app or press Back. → Task 4 test of
   `Ambient.consumes` and the TV check.
4. **Every HDMI port reported connected** (the Sony case, state −1) — no dots at all. → Task 2 test `unknownStateHasNoDot`.
5. **Overlay drift leaving the screen** on a long idle. → Task 4 test `driftStaysInsideTheArea`.

---

### Task 1: Now Playing rules

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/NowPlaying.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/NowPlayingTest.java`

**Interfaces:**
- Produces:
  - `static final class NowPlaying.Session { final String pkg; final int state; final boolean hasTitle; Session(String pkg, int state, boolean hasTitle) }`
  - `static int choose(List<Session> sessions, String ownPackage)` → index of the session to show, or −1. Playing
    (`PlaybackState.STATE_PLAYING`, `STATE_BUFFERING`) beats paused (`STATE_PAUSED`); ties keep list order (most
    recent first); other states, no title, or `ownPackage` are skipped.
  - `static boolean playing(int state)` → playing or buffering.
  - `static boolean[] buttons(long actions)` → `{previous, playPause, next}` from `ACTION_SKIP_TO_PREVIOUS`,
    (`ACTION_PLAY_PAUSE` or `ACTION_PLAY`/`ACTION_PAUSE`), `ACTION_SKIP_TO_NEXT`.
  - `static String line(String title, String artist)` → `"♪ Title — Artist"`, or `"♪ Title"` when artist empty.

- [ ] **Step 1: Write the failing tests:** `playingBeatsPaused` (paused Spotify first, playing YT Music second → 1);
  `firstPausedWinsAmongPaused`; `skipsStoppedErrorUntitledAndOwnPackage` (→ −1 for a list of only those);
  `bufferingCountsAsPlaying`; `buttonsFollowActions` (16|512|32 → all true; 4 only → `{false,true,false}`;
  0 → all false); `lineWithAndWithoutArtist`.
- [ ] **Step 2: Run** `./gradlew --no-daemon -q testReleaseUnitTest --tests '*NowPlayingTest'` → FAIL (missing class).
- [ ] **Step 3: Implement** `NowPlaying` (PlaybackState int constants only; no Android objects).
- [ ] **Step 4: Run** → PASS; full suite green.
- [ ] **Step 5: Commit** `Launcher: Now Playing rules`.

### Task 2: Live dots on the switch-row pills

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/SwitchRow.java`, `MainActivity.java` (`inputCallback` ~314, `buildSwitchRow`, `switchPill`)
- Create: `launcher/app/src/main/res/drawable/pill_live_dot.xml`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SwitchRowTest.java`

**Interfaces:**
- Produces: `static boolean SwitchRow.live(int state)` → `state == TvInputManager.INPUT_STATE_CONNECTED` (0);
  −1 (unknown), 1 (standby), 2 (disconnected) → false. `switchPill(..., int state)` takes the state.

- [ ] **Step 1: Write the failing tests** in `SwitchRowTest`: `connectedHasDot` (0 → true); `standbyAndUnpluggedHaveNone`
  (1, 2 → false); `unknownStateHasNoDot` (−1 → false).
- [ ] **Step 2: Run** `--tests '*SwitchRowTest'` → FAIL.
- [ ] **Step 3: Implement** `live`; `pill_live_dot.xml`: a layer-list with a 7dp `#34C759` oval (1dp dark ring
  `#CC000000`) at `top|end` of the icon; `buildSwitchRow` passes the listed input's `state` into `switchPill`, which
  sets `pillIcon.setForeground(...)` when `SwitchRow.live(state)` (null otherwise; never on the Live TV pill);
  `inputCallback` gains `onInputStateChanged(String inputId, int state)` → `buildSwitchRow()`.
- [ ] **Step 4: Run** → PASS; full suite, lint and Hebrew test green. Build, install, screenshot Home
  (`shots/live-dot.png`).
- [ ] **Step 5: Commit** `Launcher: a green dot on switch-row pills of HDMI devices that are on`.

### Task 3: Now Playing card

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/MediaListener.java`, `NowPlayingWatcher.java`
- Modify: `launcher/app/src/main/AndroidManifest.xml`, `res/layout/activity_main.xml`, `res/layout-iw/activity_main.xml`,
  `res/values/strings.xml`, `MainActivity.java` (fields, `onResume`/`onPause`, `showHero` 1635, dock Up ~2221)
- Create: `res/drawable/bg_np_button.xml`, `res/color/np_button_text.xml`

**Interfaces:**
- Consumes: Task 1.
- Produces:
  - `MediaListener extends NotificationListenerService` — no overrides; manifest entry with
    `android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`, `exported="true"`, intent filter
    `android.service.notification.NotificationListenerService`.
  - `final class NowPlayingWatcher` — `NowPlayingWatcher(Context, Handler, java.util.function.Consumer<Snapshot>)`;
    `void start()` / `void stop()`; `Snapshot current()`; `void previous()`, `void playPause()`, `void next()`.
    `static final class Snapshot { String pkg, appLabel, title, artist; android.graphics.Bitmap art /* nullable */; boolean playing; boolean[] buttons; }`
    — the consumer gets null when nothing should show.
  - Layout ids: `nowPlaying` (horizontal `LinearLayout`, `alpha=0`, `gone`), `npArt` (`ImageView` 96dp, rounded via
    `clipToOutline` and an oval-rect outline), `npApp`, `npTitle`, `npArtist`, `npPrev`, `npPlay`, `npNext`
    (focusable `TextView` buttons, 40dp circles, `bg_np_button`: resting glass like `bg_switch_pill`, focused white;
    text `np_button_text`: white, dark when focused; labels `⏮`, `⏸`/`▶`, `⏭`).
  - Strings: none new beyond button glyphs (inline in layout via `android:text`).

- [ ] **Step 1: Watcher.** `start()`: `getActiveSessions(new ComponentName(ctx, MediaListener.class))` in a
  try/catch `SecurityException` (log once, stay off), `addOnActiveSessionsChangedListener`, pick with
  `NowPlaying.choose` (title from `MediaMetadata.METADATA_KEY_TITLE`, artist `…_ARTIST` else `…_ALBUM_ARTIST`),
  register a `MediaController.Callback` on the chosen one (re-choose on `onPlaybackStateChanged`,
  `onMetadataChanged`, `onSessionDestroyed`), and publish a `Snapshot` (art from `…_ALBUM_ART`, `…_ART`,
  `…_DISPLAY_ICON`; else the app icon; scaled to 192 px). `stop()` unregisters everything and drops the art.
- [ ] **Step 2: Layout** the block in both layouts next to `hero` (art left; app name 11sp spaced caps, title 30sp
  one line ellipsized max 640dp, artist 15sp; buttons row 14dp below, 12dp apart).
- [ ] **Step 3: Home.** Create the watcher in `onCreate`, `start()` in `onResume`, `stop()` in `onPause`. On a
  snapshot: fill and fade in the block, hide the hero (as `showHero`'s early return does while the block is up;
  record the dock top there and place the block 14dp above it), hide buttons per `snapshot.buttons`, set ⏸/▶ from
  `playing`; null → fade out, `gone`, bring the hero back on the focused dock tile (`showHero(lastFocused, heroDockTop)`
  when `lastFocused < COLUMNS`). Dock Up with the block up → `npPlay` (remember the tile); buttons: Left/Right
  between visible buttons, stop at ends; Down → remembered tile; Up → `navHome`; OK → watcher transport call.
- [ ] **Step 4: Build, install, enable the listener** (`tools/tv.py 'cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener'`),
  confirm in `dumpsys notification | grep -A2 "enabled listeners"`. Before enabling, confirm Home starts and runs with
  no card (Review Focus 2). Unit suite, lint and Hebrew test green.
- [ ] **Step 5: Commit** `Launcher: Now Playing card in the hero spot`.

### Task 4: Ambient idle

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/Ambient.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/AmbientTest.java`
- Modify: `res/values/config.xml` (`home_idle_clock_minutes` 0 → 5; new `bool home_idle_ambient` true, with a comment),
  `Config.java` (read `home_idle_ambient` from the resource and theme JSON like `home_idle_clock_minutes`),
  `themes/README.md` (Keys table row) if `tests/` checks it, layouts (both), `MainActivity.java`
  (`showIdleClock`/`restartIdleClock` ~126/1071, `dispatchKeyEvent` ~1186, `onPause`, minute tick ~360)

**Interfaces:**
- Consumes: `NowPlayingWatcher.current()`, `NowPlaying.line`.
- Produces:
  - `static int[] Ambient.offset(java.util.Random r, int roomX, int roomY)` → `{x, y}` with `0 ≤ x ≤ roomX`,
    `0 ≤ y ≤ roomY` (room ≤ 0 → 0).
  - `static boolean Ambient.consumes(boolean ambient, int action)` → true for every key action while ambient (the
    wake key's DOWN and its UP are both eaten).
  - `static boolean Ambient.mayStart(boolean resumed, boolean windowFocus, boolean popupOpen)` → all clear.
  - Layout ids: `ambientShade` (full-screen black, `alpha=0`, `gone`), `ambientOverlay` (vertical, `alpha=0`, `gone`,
    lower-left), `ambientTime` (`TextClock`, 96sp light, `H:mm` / `h:mm`), `ambientDate` (`TextClock`
    `EEEE, d MMMM`, 18sp spaced caps), `ambientWeather` (16sp), `ambientTrack` (16sp, gone when nothing plays).

- [ ] **Step 1: Write the failing tests:** `driftStaysInsideTheArea` (10,000 draws inside `[0,roomX]×[0,roomY]`;
  zero/negative room → `{0,0}`); `wakeKeyIsEaten` (`consumes(true, DOWN)` and `(true, UP)` true; `(false, DOWN)`
  false); `startsOnlyWhenNothingElseIsOpen` (`mayStart` false for any of not resumed / no window focus / popup).
- [ ] **Step 2: Run** `--tests '*AmbientTest'` → FAIL.
- [ ] **Step 3: Implement** `Ambient`, the config key, and Home: when `homeIdleAmbient`, the idle runnable calls
  `enterAmbient()` instead of starting `ClockActivity`, guarded by `Ambient.mayStart(resumed, hasWindowFocus(),
  openPopup != null || cardPrompt != null)` (if blocked, restart the idle timer). `enterAmbient`: save each root
  child's alpha except the wallpaper image (root index 0), `sky`, `ambientShade` and `ambientOverlay`; fade them to 0
  (600 ms); show `ambientShade` at alpha 0.35; fill weather from `weatherTemp` + `weatherCondition` text, track from
  `NowPlaying.line` of `watcher.current()` (gone when null); place the overlay at `Ambient.offset` inside the lower-left
  third (minus margins) and fade it in. Minute tick: re-place and refresh track while ambient. `dispatchKeyEvent`:
  if `Ambient.consumes(ambient, action)` → on DOWN call `exitAmbient()`; return true. `exitAmbient`: restore saved
  alphas (300 ms), hide shade and overlay, restart the idle timer. `onPause` exits ambient without animation.
- [ ] **Step 4: Run** → PASS; full suite, lint, Hebrew and `tests/` green. Install a local build with
  `home_idle_clock_minutes` 1 (not committed), wait a minute on Home, screenshot `shots/ambient.png`, then rebuild
  and install with 5.
- [ ] **Step 5: Commit** `Launcher: ambient idle screen over the wallpaper`.

### Task 5: On-TV verification with the owner

**Files:**
- Modify: `../RESUME.md` (listener command; ambient key)

- [ ] **Step 1: Owner checks** (record results in the ledger):
  1. Spotify (or YouTube Music) playing, then Home: card with art, title, artist; ⏯ pauses/resumes and its glyph
     flips; ⏮ ⏭ change track; stopping playback hides the card and the greeting returns.
  2. D-pad with the card up: Up from each dock tile reaches ⏯; Left/Right stop at the ends; Down returns to that tile;
     Up from a button reaches the header.
  3. PS5 on → green dot on its pill within a few seconds; off → gone. Fire TV Stick: does the dot match reality?
  4. Leave Home 5 minutes: ambient screen with wallpaper, clock, date, weather and track; the overlay moves after a
     minute; any key (try Back and OK) wakes Home without acting; focus is where it was.
  5. With the PIN dialog or the wallpaper menu open, ambient never starts.
- [ ] **Step 2: Update `RESUME.md`** with the listener command and `home_idle_ambient`.
- [ ] **Step 3: Commit** any fixes found (each with a failing test first where the logic is testable).
