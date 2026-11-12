# News on Home and weather in the top bar: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The Worker summarises six Google News topics with Sonnet. Home rotates those headlines and opens a full-screen
deck of them. The weather moves into the top bar as an item that opens its card. A screensaver bug where the song
line goes stale is fixed too.

**Architecture:**
- **Worker:** a cron in the existing Worker (`voice-worker/worker`) stores summarised stories in D1 and serves them on
  `GET /news`, plus QR images.
- **Fetching and parsing:** the launcher fetches the list every 30 minutes (`NewsLine`) and parses it with pure,
  JVM-tested code (`NewsFeed`).
- **Display:** `MainActivity` shows the teaser and the bar's weather item. `NewsActivity` is the deck.

**Tech Stack:**
- **Launcher:** plain Java, Android SDK 34, minSdk 26, AndroidX RecyclerView, JUnit 4 with org.json for tests.
- **Worker:** Cloudflare Workers (ES modules), D1, Node 24 `node --test`, the npm package `qrcode-generator`.

**Spec:** `docs/superpowers/specs/2026-11-12-news-and-weather-bar-design.md`. The mockups are in
`docs/superpowers/specs/2026-11-12-news-mockups/`.

## Global Constraints

- The model is `claude-sonnet-5-5`, with `thinking: {type: "between_tools"}` (Sonnet 5.5 returns a 400 on
  `disabled`), effort `low`, `max_tokens` 300 and the JSON schema `{summary: string}`.
- A summary is about 60 words, made only from the article's own text. It needs at least 120 words of article text,
  and the article text sent is capped at 700 words. Below that the story is `thin`, its summary is
  `og:description` cut to 60 words or empty, and Claude is not called.
- Each run takes at most 30 new stories and the top 8 per topic. Stories are kept 48 hours. The daily cap is the var
  `NEWS_DAILY_CAP`, default 120.
- The feeds use `hl=en-IN&gl=IN&ceid=IN:en`. The topics are India (NATION), Business, Technology, Entertainment,
  Internet (a search) and Gaming (a search), with the exact feed paths in the spec's table.
- The cron is `*/30 * * * *`. The existing crons are unchanged.
- Every endpoint needs `Authorization: Bearer APP_TOKEN`.
- On the TV, the Worker address and token come from `local.properties` `voice.url` and `voice.token`, as the resValues
  `worker_url` and `worker_token`. Either one empty means no news and no change to the weather.
- Fetches have a 15-second timeout. Caps are 512 KB for `/news`, 2 MB for pictures and 1.5 MB for an article page,
  which also has a 12-second timeout.
- The teaser rotates every 12 seconds with a 250ms crossfade, or none with reduced motion. It's 320dp wide, 48dp from
  the right edge and 84dp from the top. The headline is 17sp, the meta line 12sp, and there are six 2dp bars.
- The deck's picture is 410×340dp with 16dp corners. The headline is 27sp medium, the summary 14sp light with line
  spacing 1.5.
- The key hints read exactly "Left / Right: next story · Up: topics · Back: Home". The QR reads "Scan to read the
  full story on your phone". The teaser hint reads "OK to read · N stories".
- Every view id added to `layout/activity_main.xml` is also added to `layout-iw/activity_main.xml`, which
  `tests/test_hebrew_resources.py` checks.
- Lint stays at 0 errors (`./gradlew --no-daemon -q testReleaseUnitTest lintRelease` in `launcher/`). The repo's
  Python suite passes (`tools/venv/bin/python -m unittest discover -s tests`).
- `.env`, `taste.md` and `local.properties` are never committed, and no key ever appears in a log or commit.

## Review Focus

1. **HTML entities in feed text.** Titles like `Tata &amp; Sons &#39;plan&#39;` must reach the TV as `Tata & Sons 'plan'`.
   This is Task 2's `parseFeed` test.
2. **Google's title suffix.** Google titles end in ` - Source`, and the source must be stripped from the headline once.
   A headline that itself contains " - " keeps everything before the last one. This is Task 2's test.
3. **Clock skew.** A story whose `published` is slightly in the future must show "now", never a negative age. This is
   Task 4's `age` test.
4. **A corrupt or empty reply or cache.** Bad JSON, an empty `stories` list or a missing file give an empty list: the
   teaser hides and nothing crashes. This is Task 4's `parse` tests.
5. **A topic with no stories.** That topic gets no chip in the deck, so you can never land on an empty deck. This is
   Task 4's `topics` test.

---

### Task 1: The screensaver's song line follows song changes

**Files:**
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/MainActivity.java`: `placeAmbient` (about line 3561) and
  `onNowPlaying` (about line 3468)

**Interfaces:**
- Produces: `private void fillAmbientTrack()`, which sets `ambientTrack`'s text and visibility from
  `nowPlayingWatcher.current()`.

- [ ] **Step 1:** Move the two `ambientTrack` lines out of `placeAmbient` into `fillAmbientTrack()`, and call it from
  `placeAmbient`.
- [ ] **Step 2:** In `onNowPlaying(Snapshot s)`, after showing or hiding the card, call `fillAmbientTrack()` when
  `ambientIdle` is true.
- [ ] **Step 3:** Build and install (`TV_HOST=192.168.1.6 STOCK_LAUNCHER=none launcher/build-and-install.sh`). With
  Spotify playing, leave Home untouched for `home_idle_clock_minutes` (5) until the screensaver shows. Send
  `tools/tv.py 'input keyevent MEDIA_NEXT'` (a media key doesn't count as Home input), and take a screenshot within
  3 seconds. Expected: the new song's title shows. If the key wakes Home, skip the track from the phone's Spotify
  instead.
- [ ] **Step 4:** Commit: `Launcher: the screensaver's song line follows song changes`.

### Task 2: The Worker's news helpers (pure, Node-tested)

**Files:**
- Create: `voice-worker/worker/src/news.js`
- Create: `voice-worker/worker/test/news.test.js`
- Modify: `voice-worker/worker/package.json`: add the script `"test": "node --test test/"`

**Interfaces** (all named exports of `src/news.js`, with no Workers globals so they run in Node):
- `TOPICS`: an array of `{key, label, path}` with the keys `india`, `business`, `technology`, `entertainment`,
  `internet` and `gaming`, and the paths from the spec's table.
- `feedUrl(topic) -> string`: `https://news.google.com` + path + the `hl`/`gl`/`ceid` query, with `&` or `?` placed
  correctly.
- `parseFeed(xml: string, topic: string) -> Array<{id, topic, title, source, published, glink}>`:
  - `id` is the article id after `/articles/` with the query removed
  - `published` is epoch seconds from `pubDate`
  - entities are decoded, and the title has its trailing ` - <source>` stripped
- `decoderRequest(id, ts, sig) -> string`: the urlencoded `f.req` body for `batchexecute`, as in the spec.
- `parseDecoded(text: string) -> string|null`: the publisher's URL from a `batchexecute` reply.
- `pageSigs(html) -> {ts, sig}|null`: `data-n-a-ts` and `data-n-a-sg`.
- `extractPage(html) -> {image, description, text}`:
  - `og:image` and `og:description`, with the attributes in either order
  - the text is the `<p>` text inside `<article>` when present, else all `<p>` text, with tags and entities removed,
    capped at 700 words
- `wordCount(s) -> number`, `clampWords(s, n) -> string` (adds "…" when it cuts) and `normTitle(s) -> string`
  (lower case, letters and digits only, for duplicates).

- [ ] **Step 1: Write the failing tests** in `test/news.test.js`, with small inline fixtures:
  - `parseFeed`:
    - an item `<title>Tata &amp; Sons &#39;plan&#39; - Mint</title>`, `<source>Mint</source>`,
      `<link>https://news.google.com/rss/articles/CBMiAbc?oc=5</link>` and an RFC-822 `pubDate`
    - expects `{id: "CBMiAbc", title: "Tata & Sons 'plan'", source: "Mint", topic: "business"}` and the
      `published` epoch
    - a title `A - B - Mint` gives `A - B`
  - `parseDecoded`: the reply `)]}'\n\n[["wrb.fr","Fbv4je","[\"garturlres\",\"https://www.thehindu.com/x.ece\",1]",null,null,null,"generic"]]`
    gives `https://www.thehindu.com/x.ece`, and garbage gives `null`.
  - `pageSigs`: `<div data-n-a-sg="SIG" data-n-a-ts="123">` gives `{ts: "123", sig: "SIG"}`.
  - `extractPage`:
    - `<meta content="https://i/1.jpg" property="og:image">` is read
    - `<article><p>One</p><p>Two &amp; three</p></article><p>footer</p>` gives the text `One Two & three`
    - with no `<article>`, every `<p>` is used
  - `clampWords("a b c d", 2)` gives `"a b…"`, and `wordCount("  a  b ")` gives 2.
  - `feedUrl` for `internet` contains `/rss/search?q=` and `&hl=en-IN&gl=IN&ceid=IN:en`.
- [ ] **Step 2:** Run `cd voice-worker/worker && npm test`. Expected: FAIL (the module is missing).
- [ ] **Step 3:** Implement the exports in `src/news.js` with regular expressions; don't use `DOMParser`.
- [ ] **Step 4:** Run `npm test`. Expected: all pass.
- [ ] **Step 5:** Commit in `voice-worker`: `news: feed, decoder and page helpers with tests`.

### Task 3: The Worker's news pipeline, endpoints and cron

**Files:**
- Modify: `voice-worker/worker/src/worker.js`: `askClaude` options, the router and `scheduled`
- Modify: `voice-worker/worker/src/news.js`: add `refreshNews(env, askClaude)` and `newsList(env)`
- Modify: `voice-worker/worker/schema.sql`, `voice-worker/worker/wrangler.jsonc` and `wrangler.template.jsonc`:
  add the cron `*/30 * * * *`
- Modify: `voice-worker/worker/package.json`: add the dependency `qrcode-generator`

**Interfaces:**
- Consumes: everything from Task 2.
- Produces:
  - `GET /news` returns `{updated: number, stories: [{id, topic, title, source, published, url, image, summary,
    status}]}`, newest first, at most 8 per topic
  - `GET /news/qr?id=` returns `image/gif`
  - `askClaude(env, system, user, schema, maxTokens, o)` now honours `o.thinking`, an object passed through as is,
    before its current SMART/disabled rule

- [ ] **Step 1:** In `schema.sql`, add `CREATE TABLE IF NOT EXISTS news(...)` with the spec's columns and
  `CREATE INDEX IF NOT EXISTS news_published ON news(published)`. Apply it with
  `npx wrangler d1 execute non_annoying_tv --remote --file=schema.sql`. Expected: success.
- [ ] **Step 2:** Implement `refreshNews(env, askClaude)` in `news.js` as the spec's run:
  1. Fetch the feeds and take the top 8 of each.
  2. Skip ids already stored and titles whose `normTitle` duplicates another.
  3. For each of at most 30: decode, then fetch the page with the browser UA, a 12s `AbortSignal.timeout` and a
     1.5 MB cap read from the stream. Extract.
  4. Summarise (with ≥120 words, under the daily cap in `profile` `news_day`/`news_count`), else mark `thin`.
  5. `INSERT OR REPLACE`.
  6. Delete rows older than 48h.

  The system prompt, verbatim: "Summarise the news article in about 60 words of plain, neutral English. Use only
  facts stated in the text. No opinion, no headline repeated word for word, no preamble." The user message is
  `Headline: …\nSource: …\n\n<text>`. Each story is in its own try/catch, so one failure never stops the run.
  Returns `{fetched, added, summarised, thin}`.
- [ ] **Step 3:** Implement `newsList(env)`: newest first, at most 8 per topic, `updated` = the newest `at`. Add the
  routes to `fetch`:
  - `GET /news` returns `Response.json(await newsList(env))`
  - `GET /news/qr` reads the row's `url || glink`, builds `qrcode(0, "M")`, `addData`, `make` and
    `createDataURL(6, 2)`, decodes the base64 GIF and returns it as `image/gif`. A missing id returns 404.
  - `POST /admin/news` runs `refreshNews` once, for the live check
- [ ] **Step 4:** In `scheduled`, `if (c.cron === "*/30 * * * *") return void await refreshNews(env, askClaude);`
  before the HOURLY branch. In `askClaude`, `thinking: o.thinking || {type: o.model === SMART ? "adaptive" : "disabled"}`.
  Pass `{model: "claude-sonnet-5-5", thinking: {type: "between_tools"}}` from `refreshNews`.
- [ ] **Step 5:** Run `npm install qrcode-generator && npm test && npx wrangler deploy`. Expected: the tests pass and
  the deploy lists three crons.
- [ ] **Step 6: Live check.** Run `curl -s -X POST -H "Authorization: Bearer $APP_TOKEN" $WORKER_URL/admin/news`,
  with both values read from `.env` in the shell and never printed.
  - Expected: `added` > 20 and `summarised` > 0.
  - Then `curl … /news | jq '.stories | length, (map(.status) | group_by(.) | map({(.[0]): length}))'`.
  - Read three summaries next to their article pages and confirm they say nothing the article doesn't.
  - `curl … "/news/qr?id=<id>" -o qr.gif` gives a GIF that `sips -g pixelWidth` reads.
- [ ] **Step 7:** Commit in `voice-worker`: `news: Sonnet-summarised Google News every 30 minutes, /news and QR`.

### Task 4: `NewsFeed`, parsing and rotation on the TV (JVM-tested)

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/NewsFeed.java`
- Create: `launcher/app/src/test/java/com/gathin/tvhome/NewsFeedTest.java`

**Interfaces:**
- Produces:
  - `final class NewsFeed`
  - `static final class Story { final String id, topic, title, source, url, image, summary; final long published;
    final boolean thin; }`
  - `static List<Story> parse(String json)`: empty on null, bad JSON or a missing `stories`; skips stories with no
    id or title
  - `static List<Story> rotation(List<Story> s)`: newest first, and no topic twice in a row when another topic is
    left
  - `static String age(long publishedSec, long nowSec)`: "now" under 60s or in the future, "N min ago", "N h ago"
    under 24h, else "yesterday"
  - `static List<String> topics(List<Story> s)`: present topics in the order india, business, technology,
    internet, entertainment, gaming
  - `static List<Story> byTopic(List<Story> s, String topic)`: `"all"` returns them all
  - `static String label(String topic)`: "India", "Business", "Technology", "Internet", "Entertainment", "Gaming"
  - `static int color(String topic)`: the dot colour, one ARGB per topic, picked at implementation

- [ ] **Step 1: Write the failing tests:**
  - `parseFullAndThin`: two stories, one with status `thin`. Expect the fields and `thin`.
  - `parseBadJsonIsEmpty`: the input `"{"`.
  - `parseEmptyStoriesIsEmpty`.
  - `parseSkipsStoryWithoutTitle`.
  - `rotationSpreadsTopics`: published times with topics a,a,b,a,b in descending order give a,b,a,b,a.
  - `ageStrings`: (1000, 1030) gives "now", (1000, 900) gives "now", (0, 720) gives "12 min ago", (0, 3·3600)
    gives "3 h ago", (0, 30·3600) gives "yesterday".
  - `topicsOnlyPresentInFixedOrder`: gaming and india give [india, gaming].
  - `byTopicAll`.
- [ ] **Step 2:** Run `cd launcher && ./gradlew --no-daemon -q testReleaseUnitTest --tests '*NewsFeedTest*'`.
  Expected: FAIL to compile.
- [ ] **Step 3:** Implement `NewsFeed` with `org.json`.
- [ ] **Step 4:** Run the same command. Expected: PASS.
- [ ] **Step 5:** Commit: `Launcher: NewsFeed parses and orders the Worker's news`.

### Task 5: Weather in the top bar

**Files:**
- Modify: `launcher/app/src/main/res/layout/header_alchemist.xml`: add `navWeather` between `navSettings` and
  `clock24`
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/WeatherLine.java`
- Modify: `launcher/app/src/main/java/com/gathin/tvhome/MainActivity.java`: `setUpWeatherCard`, `navKeys` and the
  `navItems` array
- Modify: `launcher/app/src/main/res/layout/activity_main.xml` and `layout-iw/activity_main.xml`: the card starts
  `gone`

**Interfaces:**
- Produces:
  - `navWeather`: a focusable horizontal LinearLayout, background `@drawable/nav_item_bg`, padding 8dp, holding
    `navWeatherIcon` (a `WeatherIconView`, 18dp) and `navWeatherTemp` (14sp, `@string/font_light`, `@color/nav_text`)
  - `WeatherLine.attachBarItem(View item)`: `bind()` also fills the item's icon and temperature, and the item shows
    only with a fresh reading
  - `WeatherLine.setOpen(boolean on)`: shows or hides the card, expanded
  - `boolean isOpen()`

- [ ] **Step 1:** Add `navWeather` to the header with `nextFocusLeft="@id/navSettings"`, `nextFocusRight` on
  itself, and `navSettings.nextFocusRight="@id/navWeather"`. Add it to `navItems`.
- [ ] **Step 2:** In `WeatherLine`:
  - add `attachBarItem`, `setOpen` and `isOpen`
  - with a bar item attached, `refresh` and `start` no longer make the card visible; the item's visibility follows
    their freshness rule instead
- [ ] **Step 3:** In `MainActivity`:
  - When `cfg.alchemistHeader` and weather are on: call `weatherLine.attachBarItem(navWeather)`.
  - **OK** on `navWeather` toggles `setOpen`. Losing focus calls `setOpen(false)`.
  - **Back** while open closes it and is consumed. **Down** while open closes it, then follows `navKeys`.
  - The card is made non-focusable, and its key listener goes.
  - Remove the "Down from navSettings/navRefresh goes to the weather card" branch in `navKeys`.
- [ ] **Step 4:** Build and install. On the TV, via `tools/tv.py` key presses and screenshots:
  - Right to the weather item shows the ring.
  - OK opens the card; OK again closes it; Back closes it; Left closes it and moves to the gear.
  - Down from any header item goes to the dock.

  Compare against `docs/superpowers/specs/2026-11-12-news-mockups/weather.jpg`.
- [ ] **Step 5:** Run lint and the Python tests. Commit: `Launcher: weather lives in the top bar and opens its card`.

### Task 6: The news teaser on Home

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/NewsLine.java`
- Create: `launcher/app/src/main/res/drawable/bg_news_scrim.xml` (a radial gradient, `#6B000000` to transparent) and
  `bg_news_bar.xml` (a 2dp rounded bar, 25% white, with a white ClipDrawable layer)
- Modify: `launcher/app/build.gradle`: the resValues `worker_url` and `worker_token`, from `voice.url` and
  `voice.token`
- Modify: `layout/activity_main.xml` and `layout-iw/activity_main.xml`: `newsTeaser` (a focusable vertical
  LinearLayout with background `@drawable/nav_item_bg`) holding `newsHeadline`, `newsMeta`, `newsBars` (six Views)
  and `newsHint`, with `bg_news_scrim` on a sibling `newsScrim` behind it
- Modify: `MainActivity.java`
- Modify: `res/values/strings.xml`: `news_hint` "OK to read · %1$d stories" (translatable false)

**Interfaces:**
- Consumes: `NewsFeed.parse`, `rotation`, `age`, `label` and `color`. `Http.get(url, headers, timeoutMs, maxBytes)`.
- Produces:
  - `NewsLine(Context ctx, String baseUrl, String token, Listener l)` with
    `interface Listener { void onStories(List<NewsFeed.Story> rotation); }`
  - `start()` and `stop()`: a 30-minute refresh while started
  - `List<NewsFeed.Story> stories()`
  - the cache file `news.json` in `getFilesDir()`, read at construction and written after a good fetch

- [ ] **Step 1:** Implement `NewsLine`, following `WeatherLine`'s threading: a single-thread executor and a main
  Handler. It never deletes the cache when a fetch fails.
- [ ] **Step 2: Teaser in `MainActivity`.**
  - **Show:** with worker values set, create `NewsLine` and start or stop it with Home. `onStories` shows the teaser
    when the list isn't empty.
  - **Rotation:** a Handler step every 12s while Home is resumed, not `ambientIdle`, the weather card closed and the
    teaser not focused. Fill the headline, the meta (`label · source · age`, with the dot from `color`) and the bars:
    `current % 6` filling over 12s with an `ObjectAnimator` on the ClipDrawable level, static with reduced motion.
  - **Focused:** the hint shows and rotation pauses. Left and Right step the index. OK starts `NewsActivity` with the
    extra `story_id`.
  - **Hide** in `enterAmbient`, and while the weather card is open.
- [ ] **Step 3: Focus.**
  - Add `newsTeaser` to the groups in the dock's Up `nearestByX` call.
  - Up from the teaser goes to `nearestByX(centerX(teaser), navItems)`.
  - Down from a nav item goes to the teaser when the teaser is shown and the item's centre is within its horizontal
    span, else `focusTile(lastFocused % COLUMNS)`.
  - Down from the teaser goes to `focusTile(nowPlayingReturn)`. Set `nowPlayingReturn` when arriving from a tile.
- [ ] **Step 4:** Build and install. On the TV:
  - the teaser appears and rotates (three screenshots 12s apart show different headlines)
  - Up from Spotify focuses it with the ring, and the hint and paused rotation show
  - Left and Right change the story; Down returns to Spotify; Up goes to the nearest header item
  - the cache survives a failed fetch: install one build with a wrong `voice.token` in `local.properties`, which
    gets a 401, restart Home, and the cached stories still show; then reinstall with the right token
  Compare against `home.jpg` and `focus.jpg`.
- [ ] **Step 5:** Run lint, the Python tests (layout-iw) and the JVM tests. Commit:
  `Launcher: rotating news headline on Home`.

### Task 7: The full-screen news deck

**Files:**
- Create: `launcher/app/src/main/java/com/gathin/tvhome/NewsActivity.java`
- Create: `launcher/app/src/main/res/layout/activity_news.xml` and `item_news_chip.xml`
- Modify: `AndroidManifest.xml`: `NewsActivity`, exported false, excludeFromRecents,
  `Theme.Black.NoTitleBar.Fullscreen`
- Modify: `res/values/strings.xml`: `news_title` "News", `news_keys` "Left / Right: next story · Up: topics · Back: Home",
  `news_scan` "Scan to read\nthe full story\non your phone", `news_count` "%1$d of %2$d", `news_all` "All"
  (all translatable false)

**Interfaces:**
- Consumes:
  - `NewsFeed.parse`, `byTopic`, `topics`, `label`, `age` and `color`
  - the cache file `news.json` (read directly, so the deck opens instantly)
  - `/news/qr?id=` through `Http.get` with the Bearer header
  - the extra `story_id`

- [ ] **Step 1:** Lay out `activity_news.xml` as the spec and `deck.jpg` show:
  - `newsBg` (ImageView, centerCrop, alpha 0.38), `newsPhoto` (410×340dp, outline clip with 16dp corners)
  - `newsStory` (headline, meta, summary), `newsCount` with bars, `newsKeys`
  - `newsQr` (75dp, white rounded background) with `news_scan`
  - `newsChips` (a horizontal LinearLayout of chip TextViews, background `@drawable/nav_item_bg`)
- [ ] **Step 2: Implement `NewsActivity`.**
  - **Loading:** load the list, start at `story_id` (else 0), `show(index)`.
  - **Keys:** Left and Right step without wrapping. Up focuses the current chip. Chip Left and Right move between
    chips, and focusing a chip refilters to `byTopic` and shows index 0. Down returns to the story. Back finishes.
  - **Pictures:** loaded on a two-thread pool, decoded down to the panel size. The background is the same bitmap
    scaled to 1/16 and back up (`Bitmap.createScaledBitmap` twice, with filtering).
  - **Thin story:** `newsPhoto` gone, the headline 34sp across the left two-thirds, the background filled with
    `color(topic)` at 35% over black, and the summary shows the description or hides.
  - **QR:** fetched per story and cached in a small `LruCache<String, Bitmap>` of 8.
  - Cancel the pending loads in `onDestroy`.
- [ ] **Step 3:** Build and install. On the TV:
  - OK on the teaser opens the deck at that story; Left and Right flip and stop at the ends
  - Up, the chips and Gaming filter the stories; Back returns Home
  - a thin story shows the thin layout
  - scan the QR with a phone: ask the owner to do this. Expected: it opens the article.

  Compare against `deck.jpg`.
- [ ] **Step 4:** Run lint, the Python tests and the JVM tests. Commit: `Launcher: full-screen news deck`.

### Task 8: Real remote, notes, and the whole-branch check

**Files:**
- Modify: `../RESUME.md`: Home extras gains news and the bar's weather item. Note `NEWS_DAILY_CAP`, the 30-minute cron
  and where the summaries come from.

- [ ] **Step 1:** Ask the owner to try the real remote: D-pad from every edge of the teaser, the weather item and
  the deck, and confirm the screensaver's song line changes with the song.
- [ ] **Step 2:** Update `../RESUME.md`. It lives outside the repo, so save it; there's nothing to commit.
- [ ] **Step 3:** Hand off to the final whole-branch review.
