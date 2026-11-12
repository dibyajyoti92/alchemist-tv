# Voice Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The header's search button takes a spoken request, sends it to the owner's copy of the friend's Cloudflare
Worker, and shows the streamed reply and picks on an Alchemist-styled results screen; OK opens a pick in its app.

**Architecture:** The friend's Worker is copied (unchanged except config) to `OnePlus TV Modding/voice-worker/` and
deployed with his scripts. In the launcher, Android-free classes parse the Worker's NDJSON stream and build requests
(JVM-tested); `Http.postLines` streams the response; `VoiceActivity` runs Google's recogniser
(`RECOGNIZE_SPEECH`), calls the Worker and renders results.

**Tech Stack:** Java 17, Android SDK (minSdk 26, device API 30), `org.json`, `HttpURLConnection`, JUnit 4; Worker:
Node 20, Wrangler, Cloudflare Workers/D1/Vectorize/Workers AI.

**Spec:** `docs/superpowers/specs/2026-11-12-voice-search-design.md`

## Global Constraints

- Launcher work on branch `voice-search` cut from `alchemist-tv`; commits `Launcher: …`, ending with the session's
  `Co-Authored-By` line. No new dependencies, no new permissions.
- Worker files live in `../voice-worker/` (outside the launcher repo), their own local git repo; `.env`, `taste.md`,
  `node_modules`, `wrangler.jsonc` git-ignored. Never print, log or commit `ANTHROPIC_API_KEY`, `MOTN_KEY`,
  `APP_TOKEN`; the owner pastes the first two into `.env` themselves.
- Launcher config from git-ignored `launcher/local.properties`: `voice.url` → `voice_url`, `voice.token` →
  `voice_token` (`resValue`, like `wallhaven.key`). Both empty → search button unchanged.
- New strings in `res/values/strings.xml`, `translatable="false"`, English. New layouts get no Hebrew twin (the
  Hebrew test covers `activity_main.xml` only).
- Request: trimmed text, max 600 characters. Timeouts 10 s connect, 30 s read. Posters downscaled to the card size.
- Package map: `netflix` → `com.netflix.ninja`, `prime` → `com.amazon.amazonvideo.livingroom`, `hotstar` →
  `in.startv.hotstar`, `sonyliv` → `com.sonyliv`.
- After every task: `cd launcher && ./gradlew --no-daemon -q testReleaseUnitTest lintRelease` (0 lint errors;
  JAVA_HOME `/opt/homebrew/opt/openjdk@17`, ANDROID_HOME `/opt/homebrew/share/android-commandlinetools`) and
  `tools/venv/bin/python -m unittest discover -s tests`. TV commands via `tools/tv.py` (`TV_HOST=192.168.1.6`).

## Review Focus

1. **A stream that stops half-way** (Worker timeout, Wi-Fi drop after the reply) — the picks already shown stay, and a
   failure line appears under them, not a blank screen. → Task 1 test `errorAfterPicksKeepsThem`; Task 3 behaviour.
2. **Odd speech** — empty, a single word, 2,000 characters, quotes and emoji. → Task 1 test `requestBodyIsSafe`.
3. **Picks without posters, ratings or links** — cards still render and OK says what it can't do. → Task 1 test
   `pickWithMissingFieldsIsKept`; Task 3 card fallback.
4. **Pressing Back mid-search** — the request is cancelled and nothing reopens Home's screen later. → Task 3 step
   (cancel on `onDestroy`).
5. **Duplicate picks** from `pick` lines and the final `picks` list. → Task 1 test `finalPicksReplaceStreamedOnes`.

---

### Task 0: Deploy the Worker (with the owner)

**Files:** `../voice-worker/` (copied from the friend's repo at commit `708314d`).

- [ ] **Step 1: Copy** `worker/`, `scripts/{setup_cloud,push_taste,fill_catalog,add_note}.sh`, `.env.example`,
  `taste.example.md`, `LICENSE`, `README.md`, `SETUP.md`, `.gitignore` into `../voice-worker/`; `git init`, commit
  "Import worker from atulkhola/non-annoying-tv@708314d". Check Node ≥ 20 and `npm install` in `worker/`.
- [ ] **Step 2: Keys (owner).** `cp .env.example .env`; the owner pastes `ANTHROPIC_API_KEY` and `MOTN_KEY`; set
  `COUNTRY=in`, `SERVICES=netflix,prime,hotstar,sonyliv`, `CATALOGS` with the Movie of the Night ids (check SonyLIV's
  id against the provider list; drop it if not offered in IN).
- [ ] **Step 3: Taste (owner).** Short conversation (who watches, when, loves, hates, languages, seen); write `taste.md`
  from `taste.example.md`; read it back.
- [ ] **Step 4: Cloud.** `scripts/setup_cloud.sh` (owner logs in to Cloudflare in the browser the first time), then
  `scripts/push_taste.sh`, then `scripts/fill_catalog.sh` (tell the owner first: uses MOTN quota, takes a while).
- [ ] **Step 5: Smoke test.** `curl -N -H "Authorization: Bearer $APP_TOKEN" -d '{"text":"a mind-bending thriller"}' "$WORKER_URL/ask"`
  shows `line`, `reply` and `pick` lines; then put `voice.url` and `voice.token` into `launcher/local.properties`.

### Task 1: Stream parsing and requests

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/VoiceSearch.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/VoiceSearchTest.java`

**Interfaces:**
- Produces:
  - `static final class VoiceSearch.Pick { String id, title, type, why, poster, backdrop, service, link; int year; double rating /* 0 = none */; boolean subscribed; }`
  - `interface VoiceSearch.Listener { void heart(String words); void line(String line); void reply(String reply); void pick(Pick p); void picks(List<Pick> all); void fail(String message); }`
  - `static void feed(String line, Listener l)` — one NDJSON line → at most one callback; `understood` and unknown
    stages ignored; malformed JSON ignored; a pick without `title` ignored.
  - `static List<Pick> dedupe(List<Pick> picks)` — by `id` (else title+year), order kept.
  - `static String requestBody(String said)` → `{"text": "<trimmed, ≤600 chars>"}` (empty after trim → null).
  - `static String pkg(String service)` → the Global Constraints map, null otherwise.
  - `static int[] heartRange(String said, String heart)` → `{start, end}` of `heart` in `said`, case-insensitive;
    `null` when absent or empty.

- [ ] **Step 1: Failing tests:** `eachStageCallsItsListener` (fixture lines for heart/line/reply/pick/picks/error);
  `unknownAndMalformedLinesAreIgnored`; `pickWithMissingFieldsIsKept` (only `id`+`title` → kept, rating 0, no link);
  `pickWithoutTitleIsSkipped`; `finalPicksReplaceStreamedOnes` (dedupe keeps first by id); `errorAfterPicksKeepsThem`
  (parser emits `fail` without clearing — the screen decides); `requestBodyIsSafe` (`"  hi  "` → `{"text":"hi"}`;
  quotes/emoji escaped and round-trip through `org.json`; 2,000 chars → 600; blank → null); `servicesMapToApps`;
  `heartIsFoundCaseInsensitively` / `missingHeartIsNull`.
- [ ] **Step 2: Run** `--tests '*VoiceSearchTest'` → FAIL (missing class).
- [ ] **Step 3: Implement** `VoiceSearch` with `org.json`; field names from the spec §4 (`open.service`, `open.link`,
  `open.subscribed`, `rating`, `year`, `why`, `poster`, `backdrop`).
- [ ] **Step 4: Run** → PASS; suite green.
- [ ] **Step 5: Commit** `Launcher: voice search stream parsing`.

### Task 2: Streaming POST

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/Http.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/HttpTest.java`

**Interfaces:**
- Produces: `static void Http.postLines(String url, Map<String,String> headers, String jsonBody, int connectMs, int readMs, java.util.function.Consumer<String> onLine, java.util.function.BooleanSupplier cancelled) throws IOException`
  — POSTs `application/json`, throws `IOException("HTTP <code>")` on non-2xx, then calls `onLine` per line as it
  arrives (UTF-8), stopping early when `cancelled` returns true.

- [ ] **Step 1: Failing tests** with the throwaway server: `postLinesStreamsEachLine` (server sends three lines; all
  arrive in order; server saw the bearer header and body); `postLinesThrowsOnHttpError` (401 → IOException);
  `postLinesStopsWhenCancelled` (cancel after the first line → one line delivered).
- [ ] **Step 2: Run** `--tests '*HttpTest'` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS; suite green.
- [ ] **Step 5: Commit** `Launcher: streaming POST for voice search`.

### Task 3: The results screen

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/VoiceActivity.java`, `res/layout/activity_voice.xml`,
  `res/layout/item_voice_pick.xml`, `res/drawable/bg_voice_tag.xml`
- Modify: `AndroidManifest.xml` (activity, `excludeFromRecents`, same theme as `ClockActivity`), `res/values/strings.xml`,
  `launcher/app/build.gradle` (`voice_url`, `voice_token` resValues)

**Interfaces:**
- Consumes: `VoiceSearch.*`, `Http.postLines`.
- Produces: `VoiceActivity` — started by Home with no extras; on create it launches `RECOGNIZE_SPEECH`
  (`EXTRA_LANGUAGE_MODEL_FREE_FORM`, `EXTRA_PROMPT` "What do you feel like watching?"); result text → search; no text
  → `finish()`. Strings: `voice_prompt`, `voice_not_on_apps` "Not on your apps", `voice_missing_app` "%1$s isn't
  installed", `voice_failed` "Couldn't reach the search. Check the internet and try again.", `voice_try_again`
  "Try again".

- [ ] **Step 1: Layout.** Background: the current wallpaper (Config/`WallpaperPlayer` file shown last, from the
  `wallpaper_rotation` prefs `image` name in the theme's `wallpapers/` folder) decoded downscaled, plus a 55 % black
  shade; left column (margins 64dp): the request (26sp light, quotes, `heartRange` span white, rest 60 % white), the
  current line (16sp, fades between lines), the reply (20sp); a horizontal `RecyclerView` of `item_voice_pick` cards
  (poster 133×200dp rounded 12dp, title 14sp one line, "2024 · ★ 7.9" 12sp, "Not on your apps" tag when not
  subscribed) with the launcher's glass focus scale (1.08) and the focused card's `why` under the row (15sp); a
  failure view (message + "Try again" button) hidden until needed.
- [ ] **Step 2: Behaviour.** Search on a single background thread; callbacks posted to the main thread; `pick` appends,
  `picks` replaces with `dedupe`; first card takes focus; `fail` after picks keeps them and shows the message under
  the row, before any pick shows the failure view with Try again focused (resends the same words). Back cancels the
  request (`cancelled` flag checked by `postLines`) and finishes; `onDestroy` sets it too.
- [ ] **Step 3: Open.** OK on a card: not subscribed → toast `voice_not_on_apps`; else `ACTION_VIEW` `link` with
  `setPackage(pkg)` if it resolves, else the app's leanback/launch intent, else toast `voice_missing_app`.
- [ ] **Step 4: Posters** load on a small executor with `Http.get` (2 MB cap), decoded to the card size; failure leaves
  the title-on-dark card.
- [ ] **Step 5: Build, lint, tests green; commit** `Launcher: voice search results screen`.

### Task 4: The search button

**Files:** Modify `MainActivity.java` (the `navSearch` click at ~3180 region).

- [ ] **Step 1:** When `voice_url` and `voice_token` are both non-empty, `navSearch` click → start `VoiceActivity`;
  long-press → `openSearch()` (today's behaviour). Empty config → unchanged.
- [ ] **Step 2:** Build, install, tests and lint green; commit `Launcher: the search button starts voice search`.

### Task 5: On-TV check with the owner

- [ ] 🔍 → Google's voice screen → speak → lines, reply, posters stream in; focus on the first poster.
- [ ] OK opens a Netflix, a Prime Video and a JioHotstar pick (owner confirms the title page, those apps block
  screenshots); a not-subscribed pick shows its tag and message.
- [ ] Back mid-search returns Home and nothing reappears; hold OK on 🔍 opens Google Assistant.
- [ ] Wi-Fi off (or a wrong token) → failure view; Try again works once restored.
- [ ] Update `../RESUME.md`: the Worker folder, how to update taste (`push_taste.sh`), and the `local.properties` keys.
