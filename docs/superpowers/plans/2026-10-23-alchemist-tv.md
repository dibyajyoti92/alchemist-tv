# Alchemist TV Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the CleanYourTV launcher on the OnePlus Q1 into "Alchemist TV": wordmark header, "Welcome Back!", a 5-app glass dock, a "switch to" input row with frosted-gradient focus, live Bengaluru weather, and wallpapers synced from Tastemaker.

**Architecture:** A fork on branch `alchemist-tv`, same package `com.gathin.tvhome`. Pure logic (parsing, filtering, diffing, crop math, icon choice) lives in small Android-free classes tested on the JVM; thin Android classes do I/O and views; `MainActivity` gets small hooks only. Synced pictures land in the folder `WallpaperPlayer` already rotates; Home rebuilds on its next resume when the sync's revision moved, the same pattern `Config.settingsChanged` uses.

**Tech Stack:** Java 17, Android SDK 34 (minSdk 26, device API 30), AndroidX RecyclerView + DynamicAnimation (already present), `HttpURLConnection`, `org.json` (platform; `org.json:json` added as a test-only dependency), JUnit 4.

**Spec:** `docs/superpowers/specs/2026-10-23-alchemist-tv-design.md`

## Global Constraints

- Device: OnePlus TV Q1, Android TV 11 (API 30), 1920×1080, ~2 GB RAM, TV at `TV_HOST=192.168.1.6`.
- Package stays `com.gathin.tvhome`; install over the existing launcher with `STOCK_LAUNCHER=none launcher/build-and-install.sh`.
- One new permission only: `android.permission.INTERNET`. No other new permissions, no new runtime dependencies.
- Every new behaviour sits behind a fork key in `launcher/app/src/main/res/values/config.xml`, on in this fork: `alchemist_header`, `hero_text` (`Welcome Back!`), `switch_row`, `tastemaker_sync`, `weather_line`.
- Dock order exactly: `com.google.android.youtube.tv`, `com.netflix.ninja`, `in.startv.hotstar`, `com.amazon.amazonvideo.livingroom`, `com.spotify.tv.android`; `columns` 5; `fill_dock` false.
- Tastemaker list: `GET https://vxnyfjdakstaphslpohr.supabase.co/rest/v1/tastemaker_pieces?select=id,title,kind,width,height,original_url,created_at&status=eq.live&order=created_at.desc` with headers `apikey` and `Authorization: Bearer` = the publishable key (copy `VITE_SUPABASE_PUBLISHABLE_KEY` from `~/Documents/Claude/Alchemist Inc/.env` into config string `tastemaker_key`). Image URLs are site-relative: prefix `https://alchemistinc.in`.
- Landscape filter: `kind == "image"` and `width / height >= 1.3`. Output 1920×1080 JPEG q85, file `wallpapers/tm-<id>.jpg`. ≤ 10 downloads per sync, ≤ 100 files, list timeout 15 s, image timeout 60 s, image ≤ 20 MB, skip downloads when < 200 MB free, sync due after 6 h.
- Weather: `https://api.open-meteo.com/v1/forecast?latitude=12.9716&longitude=77.5946&current=temperature_2m,weather_code`; refresh 30 min while Home is visible; hide after 3 h without a good reading.
- Wallpaper playback (theme-only keys, so they go in `themes/alchemist/config.json`): `wallpaper` true, `wallpaper_rotation_minutes` 30, `wallpaper_order` `shuffle`, `wallpaper_dim` 25, `wallpaper_captions` true, `ambient_glow` false.
- Colours: tile focus outline `#F2E8E0FF`, glow `#73A88CFF`; pill focus gradient 115° `#D9D6C4FF` → `#B39676FF` → `#8C5C46D2` → `#4DFFFFFF`; pill resting fill `#14FFFFFF`, border `#33FFFFFF`. Pill focus scale 1.08 (spring, damping ratio 0.7); sweep 400 ms; `reduced_motion` turns spring and sweep off.
- No live blur (API 31+); "frosted" = translucent gradient + 1 dp light top edge.
- Build/test environment for every command: `export JAVA_HOME=/opt/homebrew/opt/openjdk@17 ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`. Unit tests: `cd launcher && ./gradlew --no-daemon testReleaseUnitTest --tests 'com.gathin.tvhome.<Class>Test'`.
- Never commit `backup/`, `shots/`, `work/`, `tools/adbkey/`. Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

- **A sync finishes while the owner is looking at Home** → nothing flashes or rebuilds mid-view; new pictures appear after the next return to Home. Pinned in Task 4 (`rebuildNeeded` only true on a changed revision, called only from `onResume`).
- **A piece id that is not a plain UUID** (e.g. `../x`) → skipped, never used in a file path. Pinned in Task 2 (`parse` drops it).
- **A title containing a tab or newline** → captions file stays one line per picture. Pinned in Task 2 (`captionLines` replaces them with spaces).
- **The TV loses power mid-download** → no half-written picture is ever shown, leftovers are cleaned. Pinned in Task 2 (`cachedIds` ignores `.part`) and Task 4 (sync deletes `*.part` first).
- **An input named something very long** ("Living room PlayStation 5 Pro") → pill text is cut with an ellipsis, row stays on screen. Pinned in Task 8 (`pillText` caps at 22 characters).

---

### Task 1: Fork switches, INTERNET and a tiny HTTP helper

**Files:**
- Modify: `launcher/app/src/main/AndroidManifest.xml` (add `INTERNET`; add `<queries>` intents `android.intent.action.ASSIST` and `android.search.action.GLOBAL_SEARCH`)
- Modify: `launcher/app/src/main/res/values/config.xml` (add the five fork keys, `tastemaker_key`, `latitude` 12.9716, `longitude` 77.5946, dock order, `columns` 5, `fill_dock` false, `dock_glass` true, `app_library` true, `ambient_glow` false, `focus_overshoot` false; keep `live_tv_package` `com.oneplus.tv.android.livetv`)
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/Config.java` (read the five keys from resources only; fields `alchemistHeader`, `heroText`, `switchRow`, `tastemakerSync`, `weatherLine`)
- Modify: `launcher/app/build.gradle` (`testImplementation 'org.json:json:20231013'`)
- Create: `launcher/app/src/main/java/com/gathin/tvhome/Http.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/HttpTest.java`

**Interfaces:**
- Produces: `static byte[] Http.get(String url, Map<String,String> headers, int timeoutMs, int maxBytes) throws IOException` — throws on non-2xx, on timeout, and when the body exceeds `maxBytes`. Config fields above (`String heroText`, others `boolean`).

- [ ] **Step 1: Write the failing test** — start `com.sun.net.httpserver.HttpServer` on `127.0.0.1:0` with three handlers:

```java
@Test public void returnsBodyAndSendsHeaders()  // /ok echoes header "apikey" → assertEquals("k", new String(Http.get(base+"/ok", Map.of("apikey","k"), 2000, 1024), UTF_8))
@Test(expected = IOException.class) public void throwsOnNon2xx()      // /missing answers 404
@Test(expected = IOException.class) public void throwsWhenBodyTooBig() // /big answers 2048 bytes, maxBytes 1024
```

- [ ] **Step 2: Run** `./gradlew --no-daemon testReleaseUnitTest --tests 'com.gathin.tvhome.HttpTest'` — Expected: FAIL, `Http` does not exist.
- [ ] **Step 3: Implement `Http.get`** with `HttpURLConnection`, connect and read timeouts both `timeoutMs`, read into a buffer that stops at `maxBytes + 1`.
- [ ] **Step 4: Run the test** — Expected: PASS. Then run the whole suite `./gradlew --no-daemon testReleaseUnitTest` — Expected: PASS (config changes break nothing).
- [ ] **Step 5: Commit** `git commit -m "Launcher: Alchemist fork switches, INTERNET and Http helper"`

---

### Task 2: Tastemaker pieces — parse, filter, diff, captions

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/TastemakerPieces.java` (no Android types)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/TastemakerPiecesTest.java`

**Interfaces:**
- Produces:
  - `static final class Piece { final String id, title, url; final int width, height; }` (`url` already absolute)
  - `static List<Piece> parse(String json)` — keeps only `kind=="image"`, `width/height >= 1.3`, id matching `^[0-9a-f-]{36}$`, non-empty `original_url`; keeps input order (newest first); malformed array → empty list; malformed element → skipped.
  - `static String absoluteUrl(String relativeOrAbsolute)` — prefixes `https://alchemistinc.in` when it starts with `/`.
  - `static String fileName(String id)` → `"tm-" + id + ".jpg"`
  - `static Set<String> cachedIds(String[] fileNames)` — ids from `tm-<id>.jpg`; ignores `.part` and any other name.
  - `static final class Diff { final List<Piece> download; final List<String> delete; final boolean capped; }`
  - `static Diff diff(List<Piece> live, Set<String> cached, int maxDownloads, int maxFiles)` — target = the newest `maxFiles` live pieces; `download` = target pieces not cached, newest first, at most `maxDownloads`; `capped` true when more were waiting; `delete` = cached ids not in target (gone from Tastemaker, or pushed out by newer pieces).
  - `static List<String> captionLines(List<Piece> kept)` → `fileName(id) + "\t" + "from the tastemaker · " + title` with `\t`, `\r`, `\n` in titles replaced by spaces.

- [ ] **Step 1: Write the failing tests**

```java
@Test public void keepsLandscapeImagesOnly()      // 2944x1648 image kept; 928x1232 portrait, 1000x1000 square, 1920x1080 video dropped
@Test public void dropsUnsafeOrMissingIds()       // id "../etc" and missing id dropped; valid uuid kept
@Test public void makesUrlsAbsolute()             // "/media/tastemaker/a.png" → "https://alchemistinc.in/media/tastemaker/a.png"; "https://x/y" unchanged
@Test public void malformedJsonGivesEmptyList()   // parse("{") → empty
@Test public void cachedIdsIgnorePartAndOtherFiles() // {"tm-<uuid>.jpg","tm-<uuid2>.jpg.part","captions.txt","dusk.jpg"} → {uuid}
@Test public void diffDownloadsNewestFirstUpToCap() // 12 new, cap 10 → 10 downloads in input order, capped == true
@Test public void diffDeletesPiecesNoLongerLive()  // cached {a,b}, live {b} → delete [a], download []
@Test public void diffDropsOldestOverFileLimit()  // 105 live (newest first), the oldest 100 cached, maxFiles 100 → download the 5 newest, delete the 5 oldest
@Test public void captionLinesAreOneLineEach()     // title "night\tswimmers\n2" → "tm-<id>.jpg\tfrom the tastemaker · night swimmers 2"
```

- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.TastemakerPiecesTest'` — Expected: FAIL, class missing.
- [ ] **Step 3: Implement** with `org.json.JSONArray` / `optString` / `optInt`.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Launcher: Tastemaker piece parsing, filter and sync diff"`

---

### Task 3: Wallpaper image — sample, crop, write

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/TastemakerImage.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/TastemakerImageTest.java` (pure math only)

**Interfaces:**
- Produces:
  - `static int sampleSize(int width, int height, int minShortSide)` — largest power of two keeping the short side ≥ `minShortSide` (1080).
  - `static int[] crop169(int width, int height)` → `{x, y, w, h}`, centred, `w:h == 16:9` within 1 px.
  - `static boolean write(File source, File target)` (Android) — decode with `sampleSize`, crop with `crop169`, scale to 1920×1080, JPEG q85 to `target.getPath() + ".part"`, then rename to `target`; returns false and deletes the `.part` on any failure including `OutOfMemoryError`.

- [ ] **Step 1: Write the failing tests**

```java
@Test public void sampleKeepsShortSideAtLeast1080() // (2944,1648,1080) → 1; (5888,3296,1080) → 2; (1232,928,1080) → 1
@Test public void cropsWideImagesAtTheSides()       // (2944,1648): h 1648, w 2930, x 7, y 0
@Test public void cropsTallerImagesTopAndBottom()   // (1232,928): w 1232, h 693, x 0, y 117
@Test public void exact169IsUntouched()             // (1920,1080) → {0,0,1920,1080}
```

- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.TastemakerImageTest'` — Expected: FAIL.
- [ ] **Step 3: Implement** the two math methods, then `write` with `BitmapFactory.Options.inSampleSize`, `Bitmap.createBitmap(src, x, y, w, h)`, `Bitmap.createScaledBitmap(..., 1920, 1080, true)`, recycling every intermediate bitmap.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Launcher: Tastemaker wallpaper crop and write"`

---

### Task 4: Sync runner, Home hook and the Alchemist theme

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/TastemakerSync.java`
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/MainActivity.java` (new fields `Config config` — the `cfg` loaded in `onCreate`, kept for `onResume`/`onPause` hooks here and in Task 6 — and `long tastemakerRevision` set in `onCreate`; in `onResume`, before `restartIdleClock()`: if `TastemakerSync.rebuildNeeded(tastemakerRevision, TastemakerSync.revision(this))` → `recreate(); return;` then `TastemakerSync.maybeRun(this, config)` when `config.tastemakerSync`)
- Create: `themes/alchemist/config.json` (the playback keys from Global Constraints; they are theme-only keys, so the theme is required). The spec's "bundled first wallpaper" ships as this theme's `wallpaper.jpg` instead of inside the APK — same file the player falls back to, no APK growth: `themes/alchemist/wallpaper.jpg` (the owner's test image: `sips -s format jpeg -s formatOptions 85 -z 1080 1920 "$HOME/Downloads/wallpapers/ChatGPT Image Oct 23, 2026, 05_59_43 PM.png" --out themes/alchemist/wallpaper.jpg`), `themes/alchemist/screenshot.jpg` (copy of `work/mockup/layout.png` scaled to 1280×720 JPEG; `tests/test_themes.py` requires one)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/TastemakerSyncTest.java`

**Interfaces:**
- Consumes: `Http.get`, `TastemakerPieces.*`, `TastemakerImage.write`, `Config.dir(ctx)`, `Config.tastemakerSync`.
- Produces:
  - `static boolean due(long nowMs, long lastOkMs, boolean lastCapped, boolean anyCached)` — true when `!anyCached`, or `lastCapped`, or `nowMs - lastOkMs >= 6 h`.
  - `static boolean rebuildNeeded(long seen, long current)` → `seen != current`.
  - `static long revision(Context)`; `static void maybeRun(Context, Config)` — one sync at a time on a single-thread executor; SharedPreferences `"tastemaker"` keys `last_ok`, `capped`, `revision`.
- Sync order inside `maybeRun`: delete `wallpapers/*.part` → if `< 200 MB` free skip downloads → fetch list (15 s, 512 KB cap) → `diff(…, 10, 100)` → download each to cache dir (60 s, 20 MB) then `TastemakerImage.write` into `wallpapers/` → delete removed → rewrite `wallpapers/captions.txt` from `captionLines` for pieces now on disk → if any file changed, `revision++` → save `last_ok`, `capped`. Any exception: log once, leave files and `last_ok` as they were.

- [ ] **Step 1: Write the failing tests**

```java
@Test public void dueWhenNothingCached()          // due(now, now, false, false) → true
@Test public void dueAgainAtOnceWhenCapped()      // due(now, now - 60_000, true, true) → true
@Test public void notDueWithinSixHours()          // due(now, now - 5*3600_000L, false, true) → false
@Test public void dueAfterSixHours()              // due(now, now - 6*3600_000L, false, true) → true
@Test public void rebuildOnlyWhenRevisionMoved()  // rebuildNeeded(3,3) false; rebuildNeeded(3,4) true
```

- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.TastemakerSyncTest'` — Expected: FAIL.
- [ ] **Step 3: Implement `TastemakerSync`, the two `MainActivity` hooks and the theme folder.** `due`'s `anyCached` is false whenever `wallpapers/` holds no `tm-*.jpg`, so a later theme push that clears the folder refills it on the next Home.
- [ ] **Step 4: Run** the class test, then the full suite and `python3 -m unittest discover -s tests` from the repo root — Expected: PASS (theme folder has its screenshot).
- [ ] **Step 5: Commit** `git commit -m "Launcher: Tastemaker wallpaper sync and Alchemist theme"`

---

### Task 5: Alchemist header — wordmark, nav, search, settings, clock

**Files:**
- Create: `launcher/app/src/main/res/drawable/alchemist_wordmark.xml` (VectorDrawable, viewport 1323×267, one `<path>` per SVG path from `~/Documents/Claude/Alchemist Inc/public/brand/wordmark/alchemist-wordmark.svg`, `fillColor` `#FFFFFF`; convert with a throwaway script, do not commit the script)
- Create: `launcher/app/src/main/res/drawable/ic_search.xml`, `ic_settings_outline.xml` (Tabler outline, 24 dp, white stroke 1.6)
- Create: `launcher/app/src/main/res/layout/header_alchemist.xml` — left: `ImageView @id/wordmark` (30 dp tall) + `TextView` "TV" (letterSpacing 0.55, 22 sp, light); right: `TextView @id/navHome` "home" (underlined, focusable), `@id/navApps` "apps", `ImageButton @id/navSearch`, `@id/navSettings`, `LinearLayout @id/weather` (icon `@id/weatherIcon` + `@id/weatherTemp`, initially GONE), `TextView @id/clock24` (30 sp light, `TextClock` format `HH:mm`)
- Modify: `launcher/app/src/main/res/layout/activity_main.xml` (`<include layout="@layout/header_alchemist" android:visibility="gone"/>` in the top area)
- Modify: `MainActivity.java` — when `cfg.alchemistHeader`: show the include; hide `leftBlock` and `topButtons`; wire `navApps` → the existing App library dialog; `navSettings` → the existing Settings button's click and long-press handlers; `navSearch` → first resolvable of `Intent.ACTION_ASSIST`, `android.search.action.GLOBAL_SEARCH`, then `market://search?q=`; Up from the dock lands on `navHome`.
- Create: `launcher/app/src/main/java/com/gathin/tvhome/SearchIntents.java` (pure)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SearchIntentsTest.java`

**Interfaces:**
- Produces: `static List<String> SearchIntents.actions()` → `["android.intent.action.ASSIST", "android.search.action.GLOBAL_SEARCH"]` in that order (MainActivity tries each with `resolveActivity`). View ids above (Task 6 fills `weather*`).

- [ ] **Step 1: Write the failing test** `searchTriesAssistantFirst()` asserting that exact list.
- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.SearchIntentsTest'` — Expected: FAIL.
- [ ] **Step 3: Implement** the drawables, layout, `SearchIntents` and the `MainActivity` wiring.
- [ ] **Step 4: Run** the test and `./gradlew --no-daemon lintRelease assembleRelease` — Expected: PASS, lint 0 errors.
- [ ] **Step 5: Commit** `git commit -m "Launcher: Alchemist header with wordmark, nav, search and 24h clock"`

---

### Task 6: Live weather in the header

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/Weather.java` (pure) and `WeatherLine.java` (Android)
- Create: drawables `ic_wx_clear.xml`, `ic_wx_cloud.xml`, `ic_wx_fog.xml`, `ic_wx_rain.xml`, `ic_wx_storm.xml` (Tabler outline)
- Modify: `MainActivity.java` — when `config.weatherLine && config.alchemistHeader`: `weatherLine.start()` in `onResume`, `weatherLine.stop()` in `onPause`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/WeatherTest.java`

**Interfaces:**
- Produces:
  - `enum Weather.Sky { CLEAR, CLOUDS, FOG, RAIN, STORM }`
  - `static Weather.Sky sky(int wmoCode)` — 0–1 CLEAR, 2–3 CLOUDS, 45/48 FOG, 51–67 and 80–82 RAIN, 95–99 STORM, anything else CLOUDS.
  - `static final class Reading { final double temperature; final int code; }`; `static Reading parse(String json)` → null when `current.temperature_2m` or `current.weather_code` is missing.
  - `static String label(double celsius)` → `Math.round` then `"°"`, never `"-0°"`.
  - `static boolean stale(long nowMs, long readingMs)` → older than 3 h.
  - `WeatherLine(View container, ImageView icon, TextView temp, String lat, String lon)`; `start()` fetches now if the last reading is ≥ 30 min old, then every 30 min on a `Handler`; `stop()` removes callbacks. Network on a single background thread; on failure keep the last reading until `stale`, then hide `container`.

- [ ] **Step 1: Write the failing tests**

```java
@Test public void mapsWmoCodes()            // 0→CLEAR, 3→CLOUDS, 45→FOG, 63→RAIN, 81→RAIN, 95→STORM, 71→CLOUDS
@Test public void parsesCurrentReading()    // {"current":{"temperature_2m":27.4,"weather_code":3}} → 27.4, 3
@Test public void missingFieldsGiveNull()   // {"current":{}} → null; "{" → null
@Test public void labelsRoundAndNeverMinusZero() // 27.4→"27°", 27.5→"28°", -0.4→"0°"
@Test public void staleAfterThreeHours()    // stale(now, now-3*3600_000L) true; stale(now, now-2*3600_000L) false
```

- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.WeatherTest'` — Expected: FAIL.
- [ ] **Step 3: Implement** `Weather`, `WeatherLine`, the icons and the two hooks.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Launcher: live Bengaluru weather in the Alchemist header"`

---

### Task 7: Hero text and a dock-only Home

**Files:**
- Modify: `launcher/app/src/main/res/layout/activity_main.xml` (`TextView @id/heroKicker` above `heroName`: 22 sp, letterSpacing 0.35, all caps, 70 % white)
- Modify: `MainActivity.java` — when `!cfg.heroText.isEmpty()`: `heroName` shows `cfg.heroText` (92 sp light) and the focus code at the `heroName.setText(label)` site stops replacing it; `heroKicker` shows the existing greeting text (`updateGreeting()` writes it there too). When `cfg.switchRow`: the Home adapter holds only the dock apps (the rest stay reachable from `navApps`).
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/DockSlots.java` or the adapter list builder — add `static List<T> dockOnly(List<T> apps, List<String> dockPackages, Function<T,String> pkg)` (pure; keeps dock order; skips missing packages)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/DockSlotsTest.java` (add cases)

**Interfaces:**
- Produces: `DockSlots.dockOnly(...)` as above.

- [ ] **Step 1: Write the failing tests**

```java
@Test public void dockOnlyKeepsDockOrder()        // apps [netflix, youtube, prime, hotstar, localsend], dock [youtube, netflix, hotstar, prime, spotify] → [youtube, netflix, hotstar, prime]
@Test public void dockOnlySkipsUninstalled()      // spotify missing → not in result, no gap
```

- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.DockSlotsTest'` — Expected: FAIL.
- [ ] **Step 3: Implement** `dockOnly`, the hero hooks and the adapter filter.
- [ ] **Step 4: Run** the test and the full suite — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Launcher: Welcome Back hero and dock-only Home for the Alchemist fork"`

---

### Task 8: "Switch to" row

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/SwitchRow.java` (pure)
- Create: drawables `ic_controller.xml`, `ic_stick.xml`, `ic_hdmi.xml` (Tabler outline; Live TV reuses `ic_livetv`)
- Create: `launcher/app/src/main/res/layout/item_switch_pill.xml` (`LinearLayout`, 68 dp tall, fully rounded, icon 38 dp + label 25 sp + port 19 sp at 55 %), `res/drawable/bg_switch_pill.xml` (resting fill/border from Global Constraints)
- Modify: `activity_main.xml` (`LinearLayout @id/switchRow` under the dock: label "SWITCH TO" 20 sp letterSpacing 0.25 at 70 %, then pills; `nextFocusUp` → dock)
- Modify: `MainActivity.java` — `buildSwitchRow()` when `cfg.switchRow`: from `TvInputManager.getTvInputList()`, passthrough, not hidden, with a custom label on the port or its CEC device (reuse the labelling already in `showInputs`); click → `openInput(id)`; then a Live TV pill → `open(liveTvIntent)`; rebuild on resume and on the existing `inputCallback`. Down from any dock tile focuses the first pill.
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SwitchRowTest.java`

**Interfaces:**
- Produces:
  - `enum SwitchRow.Icon { CONTROLLER, STICK, HDMI, TV }`
  - `static Icon iconFor(String label)` — case-insensitive: `playstation`, `ps5`, `ps4`, `xbox`, `switch` → CONTROLLER; `fire`, `stick`, `chromecast`, `roku` → STICK; else HDMI.
  - `static String pillText(String label)` — trimmed; over 22 chars → first 21 + `…`.
  - `static <T> List<T> firstNamed(List<T> inputs, int max)` → at most `max` (3) so Live TV makes 4.

- [ ] **Step 1: Write the failing tests**

```java
@Test public void controllerForConsoles()   // "PlayStation 5", "XBOX Series X", "Nintendo Switch" → CONTROLLER
@Test public void stickForStreamers()       // "Fire TV Stick", "Chromecast" → STICK
@Test public void hdmiOtherwise()           // "Soundbar", "" → HDMI
@Test public void longLabelsAreCut()        // "Living room PlayStation 5 Pro" → 22 chars ending "…"; "Fire TV Stick" unchanged
@Test public void atMostThreeInputs()       // 5 inputs, max 3 → first 3
```

- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.SwitchRowTest'` — Expected: FAIL.
- [ ] **Step 3: Implement** `SwitchRow`, the layout, drawables and `buildSwitchRow()`.
- [ ] **Step 4: Run** — Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Launcher: switch-to row for named inputs and Live TV"`

---

### Task 9: Focus effects — dock tiles and frosted pills

**Files:**
- Create: `launcher/app/src/main/res/drawable/bg_switch_pill_focused.xml` (layer-list: 115° gradient from Global Constraints, 2 dp `#8CE8E0FF` ring, 1 dp `#80FFFFFF` top edge); make `bg_switch_pill.xml` a selector (`state_focused` → focused drawable)
- Create: `launcher/app/src/main/java/com/gathin/tvhome/PillFocus.java` (Android) + pure `Motion`-style constants in it
- Modify: `MainActivity.java` — attach `PillFocus.attach(View pill, boolean reducedMotion)` to every pill; dock tiles use outline `#F2E8E0FF` 4 dp offset 4 dp, glow `#73A88CFF` and focused scale 1.04 via the existing focus highlight and tile scale code (no new focus system)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/PillFocusTest.java`

**Interfaces:**
- Produces: `static final float PillFocus.SCALE = 1.08f`, `static final float DAMPING = 0.7f`, `static final long SWEEP_MS = 400`; `static float targetScale(boolean focused)` → 1.08 / 1.0; `static boolean animate(boolean reducedMotion)` → `!reducedMotion`; `static void attach(View pill, boolean reducedMotion)` — `SpringAnimation` on SCALE_X/Y to `targetScale`; on gaining focus a 30 % white band (`ValueAnimator` translating a gradient overlay left → right over `SWEEP_MS`); with reduced motion, scale is set instantly and no sweep.

- [ ] **Step 1: Write the failing tests** — `scalesUpOnFocus()` (targetScale true → 1.08f, false → 1.0f), `reducedMotionTurnsAnimationOff()`, `constantsMatchSpec()` (DAMPING 0.7f, SWEEP_MS 400).
- [ ] **Step 2: Run** `--tests 'com.gathin.tvhome.PillFocusTest'` — Expected: FAIL.
- [ ] **Step 3: Implement** drawables, `PillFocus` and the hooks.
- [ ] **Step 4: Run** the test, full suite, `lintRelease assembleRelease` — Expected: PASS, 0 lint errors.
- [ ] **Step 5: Commit** `git commit -m "Launcher: frosted gradient pill focus and lavender dock focus"`

---

### Task 10: Install on the Q1 and verify

**Files:** none new (screenshots go to `shots/`, git-ignored)

- [ ] **Step 1: Build and install.** `TV_HOST=192.168.1.6 STOCK_LAUNCHER=none launcher/build-and-install.sh` — Expected: `Success`, `Home now resolves to com.gathin.tvhome/.MainActivity`.
- [ ] **Step 2: Push the theme.** `TV_HOST=192.168.1.6 tools/theme.sh themes/alchemist` — Expected: Home restarts on the test wallpaper.
- [ ] **Step 3: Screenshots.** `tools/tv.py --screenshot shots/a1-home.png HOME --wait 3`; `a2-switch.png DPAD_DOWN`; `a3-pill2.png DPAD_RIGHT`; `a4-top.png DPAD_UP DPAD_UP`; `a5-apps.png DPAD_RIGHT DPAD_CENTER`. Compare each with `work/mockup/layout.png` / `layout-pill-focus.png`: wordmark, nav, weather, 24 h clock, "Welcome Back!", dock order, pills with icons, focus look.
- [ ] **Step 4: D-pad edges.** From each row press Left at the first item and Right at the last, Up from the top bar, Down from the switch row — Expected: focus stays put (screenshot each).
- [ ] **Step 5: Sync.** Press HOME three times a minute apart, then `tools/tv.py 'ls /sdcard/Android/data/com.gathin.tvhome/files/wallpapers | wc -l'` — Expected: ≥ 31 files (`tm-*.jpg` plus `captions.txt`), no `.part`. A Tastemaker caption appears bottom-right on the next picture change.
- [ ] **Step 6: Failure path.** Install a build with `tastemaker_key` set to `x`, run `tools/tv.py 'rm /sdcard/Android/data/com.gathin.tvhome/files/wallpapers/tm-*'` (no `tm-` files makes a sync due), press HOME — Expected: Home shows the theme wallpaper, no crash, no new files, weather unaffected. Reinstall the real build, press HOME — Expected: the folder refills.
- [ ] **Step 7: Reboot.** `tools/tv.py --reboot`; after boot press HOME — Expected: Alchemist Home, wallpapers and weather back.
- [ ] **Step 8: Owner checks on the real remote:** Home, Input, mic, Netflix/YouTube buttons, both switch pills actually switch to the PlayStation and the Fire TV Stick, Live TV pill opens Live TV.
- [ ] **Step 9: Real theme screenshot.** Replace `themes/alchemist/screenshot.jpg` with `shots/a1-home.png` scaled to 1280×720 JPEG ≤ 300 KB (Wi-Fi name and greeting cropped or blurred if visible). Run `python3 -m unittest discover -s tests` — Expected: PASS.
- [ ] **Step 10: Commit** anything fixed during verification, then report results with the screenshots.

---

## Addendum — owner requests after first look (23 Oct)

Approved in chat: (1) an animated weather card **under the 24 h clock, top right**, replacing the inline nav weather item; (2) an **inputs** item in the top bar opening the full Inputs menu; (3) a **refresh-wallpaper icon in the top bar** (next to search and settings) that shows another random picture at once. Units rule from execution applies: mockup px ÷ 2 = dp/sp on the Q1.

### Task 11: Animated weather card under the clock

**Files:**
- Modify: `launcher/app/src/main/res/layout/header_alchemist.xml` — remove the inline `weather` item from the nav row; add `LinearLayout @id/weatherCard` right-aligned under `clock24` (8 dp gap, GONE until a reading): frosted glass (fill `#14FFFFFF`, 1 dp border `#33FFFFFF`, 12 dp corners, padding 10×8 dp), holding `WeatherIconView @id/weatherIcon` (28 dp) then a column: `@id/weatherTemp` (20 sp light) and `@id/weatherCondition` (10 sp, 70 % white, e.g. "Partly cloudy · Bengaluru").
- Create: `launcher/app/src/main/java/com/gathin/tvhome/WeatherIconView.java` (custom View, Canvas-drawn, white strokes like the Tabler icons) and pure `WeatherMotion.java`.
- Modify: `WeatherLine.java` (bind icon kind, temperature, condition text; hide the card when stale), `Weather.java` if a condition-name mapping is needed, `strings.xml` (condition names, `translatable="false"` like the other fork strings).
- Test: `launcher/app/src/test/java/com/gathin/tvhome/WeatherMotionTest.java`

**Interfaces:**
- `WeatherIconView.setSky(Weather.Sky)`, `setAnimating(boolean)`.
- `WeatherMotion` (pure, no Android): `static float sunAngle(long ms)` — one turn per 24 s; `static float cloudDrift(long ms)` — −2..+2 dp sine, 6 s period; `static float rainDropY(long ms, int i, int n)` — n drops staggered, 0..1 fall, 900 ms period; `static boolean lightningOn(long ms)` — a double flash in the first 300 ms of every 4 s.
- Animation runs from a `ValueAnimator` (infinite) only while Home is visible (`WeatherLine.start/stop`), never when `reduced_motion` or `animations` is off (static frame). No allocations in `onDraw`.
- If Task 10 found the weather fetch failing on the TV, fix that root cause in this task.

- [ ] Step 1: failing tests — `sunTurnsOncePer24s` (0 ms → 0°, 6000 → 90°, 24000 → 0°), `cloudDriftStaysWithin2dp`, `rainDropsAreStaggeredAndWrap` (drop i of n starts at i/n offset; value in [0,1)), `lightningDoubleFlash` (on at 0–80 and 160–240 ms, off at 100 and 500 ms, repeats every 4000 ms).
- [ ] Step 2: run `--tests 'com.gathin.tvhome.WeatherMotionTest'` — FAIL.
- [ ] Step 3: implement `WeatherMotion`, `WeatherIconView`, layout, `WeatherLine` binding.
- [ ] Step 4: tests, full suite, `lintRelease assembleRelease`, Python tests — PASS.
- [ ] Step 5: commit `Launcher: animated weather card under the clock`.

### Task 12: Inputs in the top bar

**Files:** `header_alchemist.xml` (`TextView @id/navInputs` "inputs", 13 sp, between `navApps` and `navSearch`; nextFocus chain updated), `MainActivity.java` (click → the existing `showInputs()`, popup anchored under `navInputs`), `strings.xml`.
- [ ] Step 1: implement; Left/Right order home · apps · inputs · search · refresh · settings; ends still stop.
- [ ] Step 2: full suite, lint, Python tests — PASS. (No pure logic; verified on TV in Task 14.)
- [ ] Step 3: commit `Launcher: inputs item in the Alchemist header`.

### Task 13: Refresh-wallpaper icon

**Files:** `header_alchemist.xml` (`ImageButton @id/navRefresh`, `ic_refresh.xml` Tabler-outline, 15 dp, between `navSearch` and `navSettings`, content description "Next wallpaper"), `WallpaperPlayer.java` (`void next()`), `MainActivity.java` (click → `wallpaperPlayer.next()`), `WallpaperRotation.java` (pure helper if needed).
- `next()`: pick a random picture other than the one shown (existing `WallpaperRotation.pick` shuffle semantics), decode on the existing background decoder, show it the same way a timed change does (caption updates), save it as the current picture and restart the rotation timer from now. With fewer than 2 playable pictures: do nothing (no crash, no toast).
- Test: `WallpaperRotationTest` — add `nextNeverRepeatsCurrent` (3 images, 50 picks with a seeded Random, never the current) and `nextWithOnePictureKeepsIt` if `pick` returns null/same for a single image (assert the actual contract).
- [ ] Steps: failing test → implement → suite/lint/Python → commit `Launcher: refresh-wallpaper button in the Alchemist header`.

### Task 14: Re-verify on the Q1

- [ ] Build, install (`STOCK_LAUNCHER=none`), screenshots: Home resting (weather card visible under the clock), weather card close-up, inputs menu open from `navInputs`, before/after pressing `navRefresh`, nav focus walk across all six items; logcat clean of `AndroidRuntime`; refresh the theme screenshot if Home changed. Owner then checks on the real remote.
