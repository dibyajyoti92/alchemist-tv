# Spotlight Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A wallpaper feed of content cards (popular titles on Netflix, Prime Video, JioHotstar and SonyLIV in India,
new videos from the owner's YouTube subscriptions), shown on Home as a hero block with a Watch button that deep-links
into the app.

**Architecture:** The existing `TastemakerSync` worker also runs a Spotlight sync that saves card art as `sp-` files in
the theme's `wallpapers/` folder plus a `spotlight.json` of card text and links. `WallpaperPlayer` mixes cards in (or
plays only cards) and tells `MainActivity` which file is on screen; `MainActivity` swaps the greeting block for the
Spotlight block and routes Watch. Pure rules live in Android-free classes tested on the JVM.

**Tech Stack:** Java 17, Android SDK (minSdk 26, target device API 30), `org.json`, `javax.xml.parsers` (DOM),
`HttpURLConnection` via `Http`, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-10-25-spotlight-design.md`

## Global Constraints

- Branch `alchemist-tv`; fork-only behaviour; no upstream PR. Commit titles `Launcher: …` / `docs: …`, ending with the
  `Co-Authored-By` line the session gives.
- No new dependencies and no new permissions (the fork already has `INTERNET`).
- Keys only in git-ignored `launcher/local.properties`, read in `launcher/app/build.gradle` as `resValue` strings like
  `wallhaven.key`: `tmdb.key` → `tmdb_key`, `youtube.client_id` → `youtube_client_id`, `youtube.client_secret` →
  `youtube_client_secret`. Never log or commit their values.
- New strings go in `res/values/strings.xml` only, `translatable="false"`, English (as the fork's other rows).
- Any view id added to `res/layout/activity_main.xml` is added with the same tag to `res/layout-iw/activity_main.xml`
  (`tests/test_hebrew_resources.py`).
- Card limits: **3 per streaming app** (12), **8 YouTube** videos, published in the **last 7 days**, at most **2 per
  channel**; **20 cards** max. Mixed mode: **two normal pictures, then one card**; timed changes and refresh presses
  both count.
- Sync cadence: the existing **6 h** interval and **200 MB** free-space rule.
- Card art: `TastemakerImage.write` (JPEG q85, 1920×1080 crop) — the same path Wallhaven uses.
- Labels: `POPULAR ON <APP>`; `NEW ON <APP>` when first aired/released within **30 days**; `NEW FROM <CHANNEL>`.
  Synopsis: first sentence, at most **160** characters.
- Wikidata requests send `User-Agent: AlchemistTV/1.0 (personal launcher)` (Wikidata policy).
- Run after every task: `cd launcher && ./gradlew --no-daemon -q testReleaseUnitTest` (with
  `JAVA_HOME=/opt/homebrew/opt/openjdk@17 ANDROID_HOME=/opt/homebrew/share/android-commandlinetools`) and
  `tools/venv/bin/python -m unittest discover -s tests`.

### Verified on 25 Oct 2026 (these replace the spec where they differ)

| Fact | Result |
|---|---|
| YouTube `ACTION_VIEW https://www.youtube.com/watch?v=<id>`, pkg `com.google.android.youtube.tv` | Opens the video, even with the app already running |
| Netflix `ACTION_VIEW https://www.netflix.com/title/<id>`, pkg `com.netflix.ninja` | Resolves (`/title.*` filter); landing page to confirm with the owner (Netflix blocks screenshots) |
| Prime `https://www.primevideo.com/detail/…` | **Does not resolve** |
| Prime `ACTION_VIEW https://app.primevideo.com/detail?gti=<gti>`, pkg `com.amazon.amazonvideo.livingroom` | Resolves (`IgnitionActivity`); landing to confirm with the owner |
| Wikidata | Netflix ID **P1874**, Prime Video GTI **P14462** (only ~3,800 items), TMDB movie **P4947**, TMDB series **P4983** |
| JioHotstar, SonyLIV | Need IDs no public source has → open the app |
| RSS `https://www.youtube.com/feeds/videos.xml?channel_id=<id>` | Works, no key; `<entry>` has `yt:videoId`, `title`, `published`, `author/name` |
| TV DNS (AdGuard) | Resolves TMDB, Wikidata, YouTube, ytimg, OAuth hosts |

Spec deviations: RSS is parsed with `javax.xml.parsers` DOM (works on Android and in JVM tests; `XmlPullParser` is
a stub in JVM tests). TMDB uses ~20 requests a sync (8 discover + up to 12 details), and one batched Wikidata query.
The subscription list is read with `order=relevance` and feeds are fetched for the first **60** channels only, so a
large subscription list does not mean hundreds of requests per sync.

## Review Focus

1. **A sync that fails half-way** (no network, TMDB down, token revoked) — the owner expects yesterday's cards to stay,
   and `spotlight.json` never to be half-written. → Task 7 test `failedSourceKeepsItsCards`.
2. **Titles with no Netflix/Prime ID, or an app that isn't installed** — Watch should open the app, or say the app is
   missing, never crash or do nothing. → Task 5 test `noIdFallsBackToAppHome`; Task 9 TV check with an app missing.
3. **Odd text from APIs** — missing overview, very long titles, Hindi titles, overviews with no full stop — the hero
   block should stay one tidy line of synopsis. → Task 3 test `synopsisCutsCleanly`.
4. **Signing out or a revoked YouTube grant** — YouTube cards should disappear at the next sync while streaming cards
   stay. → Task 6 test `invalidGrantMeansSignedOut`; Task 7 test `signedOutDropsYouTubeCards`.
5. **Untrusted IDs and XML from the network** — a malformed id must never become a file path; a feed with a DOCTYPE
   must not be parsed. → Task 1 test `rejectsUnsafeIds`; Task 4 test `refusesDoctype`.

---

### Task 0: Owner setup (the owner does this; implementers skip)

Not code. The plan's later TV checks need it; the JVM tests do not.

- [ ] **TMDB:** create a free account at themoviedb.org → Settings → API → request a v3 key (personal use). Add
  `tmdb.key=<key>` to `launcher/local.properties`.
- [ ] **Google Cloud:** console.cloud.google.com → new project "Alchemist TV" → APIs & Services → enable **YouTube
  Data API v3** → OAuth consent screen: External, app name "Alchemist TV", add your account as test user, add scope
  `…/auth/youtube.readonly` → then **Publish app** ("In production"; unverified is fine for personal use — a warning
  screen shows at sign-in). Without publishing, Google expires the sign-in after 7 days.
- [ ] Credentials → Create OAuth client ID → type **TVs and Limited Input devices** → add
  `youtube.client_id=<id>` and `youtube.client_secret=<secret>` to `launcher/local.properties`.

### Task 1: Card model, sources table and `spotlight.json`

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/Spotlight.java`
- Modify: `launcher/app/build.gradle:22-24` (three `resValue` lines)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SpotlightTest.java`

**Interfaces:**
- Produces:
  - `enum Spotlight.Source { NETFLIX, PRIME, HOTSTAR, SONYLIV, YOUTUBE }` with fields `String key` (`netflix`, `prime`,
    `hotstar`, `sonyliv`, `youtube`), `String app` (`Netflix`, `Prime Video`, `JioHotstar`, `SonyLIV`, `YouTube`),
    `String pkg` (`com.netflix.ninja`, `com.amazon.amazonvideo.livingroom`, `in.startv.hotstar`, `com.sonyliv`,
    `com.google.android.youtube.tv`), `int tmdbProvider` (8, 119, 122, 237, 0), `int color` (0xFFE50914, 0xFF00A8E1,
    0xFF1F80E0, 0xFFF5A623, 0xFFFF0000); `static Source byKey(String)` (null when unknown).
  - `final class Spotlight.Card` — immutable: `String file, Source source, String label, String title, String meta,
    String synopsis, String uri /* nullable */, String channel /* YouTube only, else "" */, long published /* ms,
    YouTube only, else 0 */, String artUrl, long fetched`.
  - `static final String PREFIX = "sp-"`, `static final String FILE_NAME = "spotlight.json"`.
  - `static String fileName(Source s, String kind, String id)` → `sp-<key>-<kind>-<id>.jpg` (kind: `tv`, `movie`,
    `video`); throws `IllegalArgumentException` unless `id` matches `[0-9]{1,10}` (TMDB) or `[A-Za-z0-9_-]{11}`
    (YouTube).
  - `static List<Card> read(File folder)` (empty on missing/unreadable/malformed file; skips entries with unknown
    source or a file not starting with `sp-`), `static void write(File folder, List<Card> cards) throws IOException`
    (temp file + rename), plus pure `static List<Card> parse(String json)` / `static String toJson(List<Card>)`.
  - `static boolean cardTurn(int changesSinceCard)` → `changesSinceCard >= 2`.
  - `static String ageText(long publishedMs, long nowMs)` → `today`, `yesterday`, `N days ago`.
  - `static String metaLine(Card c, long nowMs)` → YouTube: `<channel> · <ageText>`; others: `c.meta`.

- [ ] **Step 1: Write the failing tests** in `SpotlightTest`:
  - `jsonRoundTripKeepsEveryField` — a NETFLIX card (uri set) and a YOUTUBE card (uri set, channel "Veritasium",
    published 1_761_000_000_000L) survive `parse(toJson(list))` field for field.
  - `malformedOrUnknownEntriesAreSkipped` — `parse("not json")` is empty; an entry with `"source":"hulu"` or
    `"file":"../x.jpg"` is dropped, a good sibling kept.
  - `rejectsUnsafeIds` — `fileName(NETFLIX,"tv","66732")` = `sp-netflix-tv-66732.jpg`;
    `fileName(YOUTUBE,"video","dQw4w9WgXcQ")` = `sp-youtube-video-dQw4w9WgXcQ.jpg`; ids `"../etc"`, `"12a"` (TMDB),
    `"short"` (YouTube) throw `IllegalArgumentException`.
  - `everyThirdIsACard` — `cardTurn(0)` false, `cardTurn(1)` false, `cardTurn(2)` true.
  - `ageReadsNaturally` — 3 h → `today`, 30 h → `yesterday`, 3 days → `3 days ago`.
- [ ] **Step 2: Run** `./gradlew --no-daemon -q testReleaseUnitTest --tests '*SpotlightTest'` → FAIL (class missing).
- [ ] **Step 3: Implement `Spotlight`** with `org.json`; `write` writes `spotlight.json.tmp` then `renameTo`, throwing
  `IOException` if the rename fails (as `TastemakerSync.writeCaptions`). Add the three `resValue` lines to
  `build.gradle` after `nsfw_pin`.
- [ ] **Step 4: Run** the same command → PASS; full unit suite green.
- [ ] **Step 5: Commit** `Launcher: Spotlight card model and spotlight.json`.

### Task 2: Content only source and the mix toggle

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/WallpaperSources.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/WallpaperSourcesTest.java`

**Interfaces:**
- Consumes: `Spotlight.PREFIX`.
- Produces: `static final String CONTENT = "content"`; `valid` accepts it; `accepts(name, source, nsfw)`: `sp-` files
  only under `CONTENT`, and under `CONTENT` nothing else; `synced(name)` counts `sp-` (so `filter`'s CONTENT
  fallback to Tastemaker/Wallhaven, then theme pictures, works unchanged); `static List<File> cards(List<File> all)`
  (the `sp-` files); `static boolean mix(Context)` / `static void saveMix(Context, boolean)` (pref `mix`, default
  false); `static boolean spotlightOn(Context)` → `CONTENT.equals(chosen(ctx)) || mix(ctx)`.
  `wantsTastemaker`/`wantsWallhaven` stay true for `CONTENT` so the fallback pictures keep syncing.

- [ ] **Step 1: Write the failing tests:** `contentPlaysOnlyCards` (`accepts("sp-netflix-tv-1.jpg", CONTENT, false)`
  true; `accepts("wh-abc123.jpg", CONTENT, false)` false; `accepts("sp-netflix-tv-1.jpg", BOTH, false)` false);
  `contentWithNoCardsFallsBackToFeeds` (`filter([wh-a, tm-b], null, CONTENT)` → both); `nsfwNeverPlaysUnderContent`;
  `cardsListsOnlySpFiles`; `contentIsValid`.
- [ ] **Step 2: Run** `--tests '*WallpaperSourcesTest'` → FAIL.
- [ ] **Step 3: Implement** the rules above.
- [ ] **Step 4: Run** → PASS; full suite green.
- [ ] **Step 5: Commit** `Launcher: Content only wallpaper source and the content-cards toggle`.

### Task 3: TMDB titles

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/SpotlightTmdb.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SpotlightTmdbTest.java`

**Interfaces:**
- Consumes: `Spotlight.Source`, `Spotlight.Card`, `Spotlight.fileName`, `Http.get`.
- Produces:
  - `static final class Title { int id; String kind /* tv|movie */; String name; String overview; String date /* yyyy-mm-dd or "" */; double popularity; String backdrop /* path or "" */; }`
  - `static String discoverUrl(String key, Spotlight.Source s, String kind)` →
    `https://api.themoviedb.org/3/discover/<kind>?api_key=<key>&with_watch_providers=<id>&watch_region=IN&sort_by=popularity.desc&language=en-US&page=1`
  - `static String detailsUrl(String key, String kind, int id)` → `https://api.themoviedb.org/3/<kind>/<id>?api_key=<key>&language=en-US`
  - `static List<Title> parseDiscover(String json, String kind)` — skips rows without `backdrop_path` or `overview`.
  - `static Map<Source, List<Title>> pick(Map<Source, List<Title>> perSource, int perApp)` — highest popularity first,
    `perApp` each, a title id+kind kept for an earlier source (enum order) is skipped for later ones.
  - `static String label(Source s, String date, long nowMs)` and `static String oneSentence(String overview)`.
  - `static String metaFromDetails(String json, String kind)` → series `2025 · Sci-fi & Fantasy · Season 5` (year of
    `first_air_date`, first genre, `Season <number_of_seasons>`); movie `2024 · Drama · 2h 10m` (year of
    `release_date`, first genre, `runtime`). Missing parts are left out.
  - `static List<Card> fetch(String key, long nowMs) throws IOException` — the network path (discover ×8,
    details ×≤12); art URL `https://image.tmdb.org/t/p/w1280<backdrop>`; `uri` left null (Task 5 fills it).

- [ ] **Step 1: Confirm provider ids** with the owner's key:
  `curl -s "https://api.themoviedb.org/3/watch/providers/tv?api_key=$KEY&watch_region=IN" | python3 -m json.tool | grep -B1 -A3 -E '"provider_name": "(Netflix|Amazon Prime Video|Jio ?Hotstar|Hotstar|Sony ?LIV)"'`.
  If an id differs from Task 1's table, change it there (and its test) first.
- [ ] **Step 2: Write the failing tests** with small inline JSON fixtures: `parseSkipsRowsWithoutArtOrOverview`;
  `pickTakesThreePerAppWithoutDuplicates` (a title present for NETFLIX and PRIME appears only under NETFLIX; PRIME
  gets its next three); `labelNewWithinThirtyDays` (`NEW ON NETFLIX` for a date 10 days old, `POPULAR ON NETFLIX` for
  400 days, and for `""`); `synopsisCutsCleanly` (`"A boy vanishes. A town searches."` → `"A boy vanishes."`; a
  300-char overview without a full stop → ≤160 chars ending `…` at a word boundary; `""` → `""`; a Hindi sentence
  ending in `।` cuts there); `metaForSeriesAndMovie`.
- [ ] **Step 3: Run** `--tests '*SpotlightTmdbTest'` → FAIL.
- [ ] **Step 4: Implement**; network failures throw `IOException` from `fetch` (Task 7 handles them).
- [ ] **Step 5: Run** → PASS; full suite green.
- [ ] **Step 6: Commit** `Launcher: TMDB popular titles per streaming app for Spotlight`.

### Task 4: YouTube subscriptions and feeds

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/SpotlightYouTube.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SpotlightYouTubeTest.java`

**Interfaces:**
- Consumes: `Spotlight.Card`, `Spotlight.fileName`, `Http.get`.
- Produces:
  - `static final class Video { String id; String title; String channel; String channelId; long published; }`
  - `static String subscriptionsUrl(String pageToken)` →
    `https://www.googleapis.com/youtube/v3/subscriptions?part=snippet&mine=true&maxResults=50&order=relevance` plus
    `&pageToken=<t>` when non-empty.
  - `static List<String> parseChannelIds(String json)` and `static String nextPageToken(String json)` (`""` at end).
  - `static String feedUrl(String channelId)`.
  - `static List<Video> parseFeed(String xml) throws IOException` — DOM, namespace-aware; throws when the text contains
    `<!DOCTYPE` (checked before parsing); skips entries whose `yt:videoId` is not `[A-Za-z0-9_-]{11}`.
  - `static List<Video> pick(List<Video> all, long nowMs)` — published within 7 days, at most 2 per channel, newest
    first, at most 8.
  - `static List<String> channels(Context, String accessToken, long nowMs) throws IOException` — cached in prefs
    `spotlight` (`yt_channels`, `yt_channels_at`), refreshed after 24 h, up to 4 pages, first 60 ids kept.
  - `static List<Card> fetch(Context, String accessToken, long nowMs) throws IOException` — label
    `NEW FROM <CHANNEL>` (channel upper-cased), art `https://i.ytimg.com/vi/<id>/maxresdefault.jpg`, uri
    `https://www.youtube.com/watch?v=<id>`, synopsis `""`. A failing single feed is skipped, not fatal.

- [ ] **Step 1: Write the failing tests:** `parsesSubscriptionPage` (ids + next token); `parsesFeedEntries` (fixture
  with two `<entry>` copied in shape from the verified feed: `yt:videoId`, `title`, `published`
  `2026-10-23T16:03:39+00:00`, `author/name`); `refusesDoctype`; `pickKeepsEightNewestTwoPerChannel` (10 videos from
  3 channels, two older than 7 days → 6 kept: newest first, ≤2 per channel); `skipsBadVideoIds`.
- [ ] **Step 2: Run** `--tests '*SpotlightYouTubeTest'` → FAIL.
- [ ] **Step 3: Implement**; `Authorization: Bearer <token>` header on the subscriptions call.
- [ ] **Step 4: Run** → PASS; full suite green.
- [ ] **Step 5: Commit** `Launcher: YouTube subscription videos for Spotlight`.

### Task 5: Watch links

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/SpotlightLinks.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SpotlightLinksTest.java`

**Interfaces:**
- Consumes: `Spotlight.Source`, `Spotlight.Card`, `SpotlightTmdb.Title` ids, `Http.get`.
- Produces:
  - `static String sparqlUrl(List<String> tmdbKeys)` — keys like `tv:66732`, `movie:603`; one query with
    `VALUES`, `P4983` for tv, `P4947` for movie, OPTIONAL `P1874` and `P14462`; endpoint
    `https://query.wikidata.org/sparql?format=json&query=<urlencoded>`.
  - `static Map<String, String[]> parseSparql(String json)` → key → `{netflixId or null, primeGti or null}`.
  - `static String uriFor(Spotlight.Source s, String netflixId, String primeGti)` — NETFLIX with id →
    `https://www.netflix.com/title/<id>`; PRIME with gti → `https://app.primevideo.com/detail?gti=<gti>`; else null.
    Ids validated: Netflix `[0-9]{5,10}`, GTI `amzn1\.dv\.gti\.[0-9a-f-]{36}`; otherwise null.
  - `static Intent intent(PackageManager pm, Spotlight.Card c)` — with `uri`: `ACTION_VIEW` + `setPackage(pkg)`,
    returned only if `pm.resolveActivity` finds it; else `getLeanbackLaunchIntentForPackage`, then
    `getLaunchIntentForPackage`; null when the app is missing. Always `FLAG_ACTIVITY_NEW_TASK`.

- [ ] **Step 1: Write the failing tests:** `sparqlUsesTheRightProperties` (decoded query contains `P4983`, `P4947`,
  `P1874`, `P14462`, `"66732"`); `parsesSparqlBindings` (fixture with Stranger Things `66732` → netflix `80057281`);
  `noIdFallsBackToAppHome` (`uriFor(NETFLIX, null, null)` null; `uriFor(HOTSTAR, …)` null; `uriFor(NETFLIX,
  "80057281", null)` = the title URL; a GTI `"amzn1.dv.gti.bad"` → null).
- [ ] **Step 2: Run** `--tests '*SpotlightLinksTest'` → FAIL.
- [ ] **Step 3: Implement** (the `intent` method is Android-only and not unit-tested; Task 9 checks it on the TV).
- [ ] **Step 4: Run** → PASS; full suite green.
- [ ] **Step 5: Commit** `Launcher: Spotlight watch links via Wikidata`.

### Task 6: YouTube sign-in (device flow) and `Http.postForm`

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/Http.java`
- Create: `launcher/app/src/main/java/com/gathin/tvhome/YouTubeSignIn.java`
- Test: `launcher/app/src/test/java/com/gathin/tvhome/HttpTest.java`, `launcher/app/src/test/java/com/gathin/tvhome/YouTubeSignInTest.java`

**Interfaces:**
- Produces:
  - `static String Http.postForm(String url, Map<String, String> form, int timeoutMs, int maxBytes) throws IOException`
    — URL-encoded body; returns the body for **any** HTTP status (error stream for ≥400); throws only on network
    errors, timeouts or over-size.
  - `YouTubeSignIn`: `static final class DeviceCode { String deviceCode, userCode, verificationUrl; int intervalSec; long expiresAtMs; }`;
    `enum Poll { PENDING, SLOW_DOWN, DENIED, EXPIRED, SIGNED_IN }`;
    `static DeviceCode parseDeviceCode(String json, long nowMs)`;
    `static Poll parsePoll(String json)`;
    `static boolean invalidGrant(String json)`;
    `static DeviceCode start(Context) throws IOException` (POST `https://oauth2.googleapis.com/device/code`,
    `client_id`, `scope=https://www.googleapis.com/auth/youtube.readonly`);
    `static Poll poll(Context, DeviceCode) throws IOException` (POST `https://oauth2.googleapis.com/token`,
    `grant_type=urn:ietf:params:oauth:grant-type:device_code`; on `SIGNED_IN` stores `refresh_token` in prefs
    `youtube_auth`);
    `static String accessToken(Context) throws IOException` (refresh grant; `null` and the refresh token cleared on
    `invalid_grant`); `static boolean signedIn(Context)`; `static void signOut(Context)`;
    `static boolean available(Context)` (client id and secret non-empty).

- [ ] **Step 1: Write the failing tests:** `HttpTest.postFormReturnsErrorBodies` (throwaway server answers 428 with
  `{"error":"authorization_pending"}`; `postForm` returns that body and the server saw
  `a=1&b=x+y`); `YouTubeSignInTest.parsesDeviceCode`; `pollStates` (`authorization_pending` → PENDING, `slow_down`
  → SLOW_DOWN, `access_denied` → DENIED, `expired_token` → EXPIRED, a body with `refresh_token` → SIGNED_IN);
  `invalidGrantMeansSignedOut`.
- [ ] **Step 2: Run** `--tests '*HttpTest' --tests '*YouTubeSignInTest'` → FAIL.
- [ ] **Step 3: Implement.** The refresh token never leaves `youtube_auth` prefs; nothing logs it.
- [ ] **Step 4: Run** → PASS; full suite green.
- [ ] **Step 5: Commit** `Launcher: YouTube sign-in with the TV device flow`.

### Task 7: Spotlight sync on the wallpaper worker

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/SpotlightSync.java`
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/TastemakerSync.java` (`maybeRun` ~75-92, `sync` ~178-231, `download` 324 → package-private)
- Test: `launcher/app/src/test/java/com/gathin/tvhome/SpotlightSyncTest.java`

**Interfaces:**
- Consumes: Tasks 1-6.
- Produces:
  - `static final class Plan { List<Card> keep, add; List<String> deleteFiles; }`
  - `static Plan plan(List<Card> existing, List<Card> streaming /* null = fetch failed */, List<Card> youtube /* null = fetch failed */, boolean signedIn, long nowMs)`
    — a null list keeps that group's existing cards (YouTube ones still pruned past 7 days); signed out drops all
    YouTube cards; cards in the fresh lists already on disk are kept (text refreshed), new ones added; others deleted;
    total capped at 12 streaming + 8 YouTube.
  - `static boolean run(Context ctx, File folder, boolean roomy, long nowMs)` — read existing cards and drop any whose
    file is missing (a picture that failed to decode or was deleted), fetch (catching `IOException` per
    group → null), fill Netflix/Prime `uri` from one Wikidata call (a failure leaves `uri` null), download `add`
    art via `TastemakerSync.download` (YouTube: `hqdefault.jpg` when `maxresdefault.jpg` fails; skipped entirely when
    not `roomy`), write `spotlight.json`, then delete `deleteFiles`; returns true when files were added or deleted.
  - In `TastemakerSync`: pref `sp_last_ok`; `maybeRun` also starts when `WallpaperSources.spotlightOn(app)` and
    (`tmdb_key` non-empty or `YouTubeSignIn.signedIn(app)`); `sync` gets `spDue` (`Wallhaven.due`-style: no cards
    cached or 6 h since `sp_last_ok`) and calls `SpotlightSync.run`, setting `sp_last_ok` on completion and bumping
    `revision` when it returns true. `static void runSpotlightNow(Context)` clears `sp_last_ok` and calls `maybeRun`.

- [ ] **Step 1: Write the failing tests:** `failedSourceKeepsItsCards` (existing 3 Netflix + 2 YouTube;
  `streaming=null`, fresh YouTube list of 2 → Netflix kept, YouTube replaced); `signedOutDropsYouTubeCards`;
  `freshListsReplaceStaleCards` (a Netflix card not in the fresh list lands in `deleteFiles`);
  `oldYouTubeCardsArePrunedEvenOnFailure` (8-day-old video, `youtube=null` → deleted); `capsAtTwentyCards`.
- [ ] **Step 2: Run** `--tests '*SpotlightSyncTest'` → FAIL.
- [ ] **Step 3: Implement** `plan` and `run`, then the `TastemakerSync` hooks.
- [ ] **Step 4: Run** → PASS; full suite green.
- [ ] **Step 5: Commit** `Launcher: Spotlight sync alongside Tastemaker and Wallhaven`.

### Task 8: Player mixing and Home's hero block

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/WallpaperPlayer.java` (`pickFresh` 215, `load` 285, `update` 180, `useSource` 253, `rescan` 263)
- Modify: `launcher/app/src/main/res/layout/activity_main.xml`, `launcher/app/src/main/res/layout-iw/activity_main.xml` (after `@id/hero`)
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/MainActivity.java` (dock Up at ~2221, `showHero` 1635, `updateGreeting` 2372, `onCreate` wiring)
- Modify: `launcher/app/src/main/res/values/strings.xml` (`spotlight_watch`: `Watch on %1$s`, `spotlight_missing`: `%1$s isn\'t installed`)

**Interfaces:**
- Consumes: `Spotlight.read/metaLine/cardTurn/Source.color`, `WallpaperSources.cards/mix/CONTENT`,
  `SpotlightLinks.intent`.
- Produces: `WallpaperPlayer.setOnShown(java.util.function.Consumer<String> onShown)` (called with the file name after
  each picture appears, including the first); `WallpaperPlayer.setHeld(boolean)` (`update()` does nothing while held).
  Layout ids: `spotlight` (vertical `LinearLayout`, `alpha=0`, `visibility=gone`), `spotlightLabel`,
  `spotlightTitle`, `spotlightMeta`, `spotlightSynopsis`, `spotlightWatch` (focusable `TextView` styled like the
  switch-row pills' focused state: white fill, dark text).

- [ ] **Step 1: Player.** Keep `cards` = `WallpaperSources.cards(all)` (refreshed in `rescan`); in `pickFresh`, when
  the effective source is not `CONTENT`, `mix(context)` is on and `cards` is not empty: if
  `Spotlight.cardTurn(prefs "mix_count")` pick a card (`WallpaperRotation.pick(cards, current, ORDER_SHUFFLE,
  random)`) and reset `mix_count` to 0, else pick normally and increment it.
- [ ] **Step 2: Layout.** Add the `spotlight` block to both layouts, matching mockup A
  (`work/mockup/spotlight-layouts.html`): label 11sp spaced caps (app name span in `Source.color`), title 48sp light
  single-line ellipsized, meta 15sp, synopsis 15sp max 2 lines width 430dp, Watch pill 14sp with 12dp top margin; a
  left-to-bottom scrim drawable behind it.
- [ ] **Step 3: Home.** `onShown(file)`: `Spotlight.read(folder)` → card for `file`? `showSpotlight(card)` :
  `hideSpotlight()`. `showSpotlight` fills the views, positions the block like `showHero` (its bottom 14dp above the
  dock top), fades it in and the `hero` block out. While a card is up, `showHero` and the minute tick's greeting
  update leave `hero` hidden. Dock Up on a dock tile with a card up → focus `spotlightWatch` (remember the tile);
  `spotlightWatch` Up → `navHome`, Down → back to the remembered tile; focus change → `wallpaperPlayer.setHeld(...)`;
  OK → `SpotlightLinks.intent`, `startActivity`, or toast `spotlight_missing` when null. The bottom-right caption
  stays hidden for `sp-` files: they have no `captions.txt` line; confirm `WallpaperPlayer.showCaption` hides the
  caption when the name is missing, and make it do so if not.
- [ ] **Step 4: Build and install** (`TV_HOST=192.168.1.6 STOCK_LAUNCHER=none launcher/build-and-install.sh`); with
  Spotlight off, screenshot Home and confirm it matches today's (`tools/tv.py --screenshot shots/spotlight-off.png`).
  Unit suite and Python tests green (Hebrew layout test included).
- [ ] **Step 5: Commit** `Launcher: Spotlight hero block on Home with a Watch button`.

### Task 9: Menu rows, sign-in dialog and on-TV verification

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/MainActivity.java` (`showSourceMenu` 3209-3259)
- Modify: `launcher/app/src/main/res/values/strings.xml`
- Modify: `../RESUME.md` (setup keys and how to sign in)

**Interfaces:**
- Consumes: `WallpaperSources.CONTENT/mix/saveMix`, `YouTubeSignIn.*`, `TastemakerSync.runSpotlightNow`.
- Produces: strings `source_content` `Content only`, `spotlight_mix_on` `Content cards: on`, `spotlight_mix_off`
  `Content cards: off`, `youtube_sign_in` `Sign in to YouTube`, `youtube_sign_out` `Sign out of YouTube`,
  `youtube_code` `Go to %1$s and enter %2$s`, `youtube_signed_in` `Signed in to YouTube`, `youtube_sign_in_failed`
  `YouTube sign-in didn\'t finish`.

- [ ] **Step 1: Menu.** When `tmdb_key` is non-empty or `YouTubeSignIn.available`: add `CONTENT` as the fourth source
  row (same check-mark pattern); add the mix toggle row unless `CONTENT` is chosen (save, then
  `applyWallpaperSource()` and `runSpotlightNow`); when `YouTubeSignIn.available`, add the sign-in or sign-out row.
- [ ] **Step 2: Sign-in dialog.** `start` on a background thread; an `AlertDialog` shows `youtube_code` with the code
  in large type; poll every `intervalSec` (+5 s on `SLOW_DOWN`) until `SIGNED_IN` (toast, `runSpotlightNow`),
  `DENIED`/`EXPIRED` (toast `youtube_sign_in_failed`) or the dialog is dismissed (polling stops).
- [ ] **Step 3: Build, install, then verify on the TV with the owner** (keys from Task 0 in place):
  1. Content only: within a sync, Home shows a card; Netflix, Prime, JioHotstar, SonyLIV and YouTube cards each
     appear over a run of refresh presses.
  2. Watch on each kind: YouTube plays the video; Netflix/Prime land on the title page (owner confirms, since both
     block screenshots) or the app home; JioHotstar/SonyLIV open the app. "App missing" is not tested on the TV
     (it would mean uninstalling an app); say so in the report — the toast path is the null branch of
     `SpotlightLinks.intent`.
  3. D-pad: Up from each dock tile reaches Watch; Down returns to that tile; Up from Watch reaches the header; the
     wallpaper doesn't change while Watch is focused.
  4. Mixed mode: with Wallhaven chosen and Content cards on, refresh presses go picture, picture, card.
  5. Sign out → next sync removes YouTube cards, streaming stay; sign in again works.
  6. Content cards off and a normal source: Home looks as before; screenshots in `shots/`.
- [ ] **Step 4: Update `RESUME.md`** with the three keys and the sign-in steps; full unit and Python suites green.
- [ ] **Step 5: Commit** `Launcher: Spotlight menu rows and YouTube sign-in` (RESUME.md is outside the repo; not committed).
