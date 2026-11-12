# News on Home, and weather in the top bar: design

Date: 12 Nov 2026 · Branch: `news` (from `alchemist-tv`) · Approved mockups: [`2026-11-12-news-mockups/`](2026-11-12-news-mockups/)
(`home.jpg`, `focus.jpg`, `weather.jpg`, `deck.jpg`; the headlines in them are samples).

## What the owner asked for

- **Weather:** the weather card hung too close under the top bar. Instead of moving it, the weather becomes a live
  item in the top bar (condition icon and temperature) next to the other icons. OK on it opens the full card.
- **News:** a smart, rotating news system like Inshorts, from Google News, shown **both** ways: a rotating headline
  on Home, and a full-screen deck you flip through.
- **Topics:** India, Business, Technology, Internet, Media & Entertainment, Gaming.
- **Summaries:** each story gets an Inshorts-style summary of about 60 words, written by **Claude Sonnet**
  (`claude-sonnet-5-5`) for cheap, efficient summarising.
- A mockup before any code. The four mockups above were approved.

Assumptions, open to correction:

- News goes into the **same Cloudflare Worker** as voice search (`voice-worker/`), which is already deployed with
  its keys. Voice search is parked, but the Worker keeps running.
- The TV reaches the Worker with the address and token already in `launcher/local.properties` (`voice.url`,
  `voice.token`). Without them, news and its views stay off.
- The full article opens on the phone through a QR code, because the TV has no good browser.

## What you see

### Top bar: weather item (`weather.jpg`)

- **Rest:** a new focusable item, `navWeather`, sits between the settings gear and the clock, showing the condition
  icon and the temperature (for example ☁ 28°). WeatherLine fills it with the data it already fetches.
- **Focused:** the header's lavender ring.
- **Open:** OK opens the existing weather card, expanded, under the item. Focus stays on `navWeather`.
  - OK again or Back closes the card. Moving focus away also closes it.
  - The card itself takes no focus, so its old key handling goes.
  - The news teaser hides while the card is open.
- **What this replaces:** the card no longer shows on Home by default. The rule "Down from the bar's right end goes
  to the weather card" goes too.

### Home: news teaser (`home.jpg`, `focus.jpg`)

- **Place:** at the top right, where the weather card was, right edge 48dp in, 320dp wide, 84dp from the top.
- **No box:** text sits on the wallpaper over a soft radial scrim, so it stays readable on any wallpaper.
- **Content:**
  - the headline, 17sp, two lines at most, ellipsized
  - a meta line, 12sp: a topic colour dot, then topic · source · age ("12 min ago")
  - six thin progress bars: one per story in the current window, with the current one filling
- **Rotation:** the next story every 12 seconds while Home is in front and not idle. A crossfade of 250ms (none with
  reduced motion). The order is newest first, spread across topics so the same topic never shows twice in a row.
- **Focused:** the lavender ring and wash, plus a hint, "OK to read · N stories". Rotation pauses. Left and Right
  step through stories, OK opens the deck at that story.
- **Focus paths:**
  - Up from a dock tile goes to the nearest of the Now Playing buttons, the teaser and the header items, by
    horizontal centre (`nearestByX`). From Prime Video or Spotify that's the teaser.
  - Up from the teaser goes to the nearest header item.
  - Down from the header items above the teaser goes to the teaser.
  - Down from the teaser goes to the dock tile you came up from.
- **Hidden** when there are no stories, while the weather card is open, and in ambient idle.

### Full-screen deck: `NewsActivity` (`deck.jpg`)

- **Background:** a blurred, darkened copy of the story's picture. The blur is a bitmap scaled down to 1/16 and back
  up, so it needs no API 31 RenderEffect.
- **Left:** the picture, 410×340dp, with 16dp corners.
- **Right:**
  - the headline, 27sp medium
  - the meta line
  - the summary, 14sp light, line spacing 1.5
- **Bottom:** "3 of 24" with progress bars, the key hints ("Left / Right: next story · Up: topics · Back: Home") and
  the QR code with "Scan to read the full story on your phone".
- **Top:** "News" and the topic chips: All, India, Business, Technology, Internet, Entertainment, Gaming.
  - Up moves focus to the chips. Left and Right pick a topic, Down returns to the story.
  - Choosing a topic filters the deck and starts at its newest story.
- **Keys:** Left and Right flip stories; the ends stop and don't wrap. Back returns to Home.
- **Thin story** (no readable article text, see below): no picture panel. The headline is set larger across the left
  two-thirds over a blurred topic colour, with the source's own description if it has one. Otherwise just the
  headline and "Scan to read on your phone". A summary is never invented.

## How it works

### Worker (`voice-worker/worker/src/worker.js`, plus `src/news.js`)

**Schedule:** a new cron, `*/30 * * * *`, runs `refreshNews(env)`. The existing crons are unchanged.

**Feeds** (Google News RSS, `hl=en-IN&gl=IN&ceid=IN:en`):

| Topic | Feed |
|---|---|
| India | `/rss/headlines/section/topic/NATION` |
| Business | `/rss/headlines/section/topic/BUSINESS` |
| Technology | `/rss/headlines/section/topic/TECHNOLOGY` |
| Entertainment | `/rss/headlines/section/topic/ENTERTAINMENT` |
| Internet | `/rss/search?q=internet OR "social media" OR online when:1d` |
| Gaming | `/rss/search?q=gaming OR "video games" OR esports when:1d` |

**Per run:**

1. Fetch the six feeds.
2. Take the top 8 items of each. Drop any story whose Google article id is already stored. Drop near-duplicates
   across topics (the same normalised title): the first topic keeps the story.
3. For each new story, at most 30 a run:
   1. **Real link:** decode Google's link to the publisher's URL. GET `news.google.com/rss/articles/<id>` and read
      `data-n-a-sg` and `data-n-a-ts`. Then POST `batchexecute` (`Fbv4je`, `garturlreq`) and read the URL from the
      reply. Proven in the 12 Nov spike: 5 of 5 links resolved.
   2. **Page:** fetch the article with a browser User-Agent, a 12-second timeout and a 1.5 MB cap. Take `og:image`,
      `og:description` and the article text, capped at 700 words. The text is the `<p>` text inside `<article>` when
      the page has one, else all `<p>` text. In the spike, 3 of 5 pages were readable: The Hindu, FXStreet and
      Moneycontrol. Reuters returned 401 and one site redirected.
   3. **Summary:** with at least 120 words of text, ask Sonnet for the summary. Otherwise the story is `thin`, its
      summary is `og:description` cut to 60 words or empty, and no Claude call is made.
4. Keep 48 hours of stories. Delete older rows.

**Claude call:** `askClaude` with `model: "claude-sonnet-5-5"`, `thinking: {type: "between_tools"}` (Sonnet 5.5 returns
a 400 on `disabled`), effort `low` and `max_tokens` 300. The output is a JSON schema `{summary: string}`.
- **System prompt:** write a neutral summary of about 60 words, in plain English, using only facts in the given text,
  with no opinion and no headline repeated word for word.
- **User message:** the headline, the source and the article text.
- A refusal, `max_tokens` or an error leaves the story `thin`.

**Cost:**
- Sonnet 5.5 costs $2 per million input tokens and $10 per million output tokens. One summary is about 1,000 input
  and 100 output tokens, so about $0.003.
- A daily cap, the var `NEWS_DAILY_CAP` (default 120), keeps it near $0.36 a day at most, about $11 a month. Real
  churn is usually lower.
- Stories already summarised are never sent again.

**Storage** (D1, added to `schema.sql`):
`news(id TEXT PRIMARY KEY, topic TEXT, title TEXT, source TEXT, published INTEGER, glink TEXT, url TEXT, image TEXT,
summary TEXT, status TEXT, at INTEGER)`, plus an index on `published`. The day's summary count lives in `profile`
(`news_count`, `news_day`).

**Endpoints** (both require `Authorization: Bearer APP_TOKEN`, like the rest):
- `GET /news` returns `{updated, stories: [...]}`, newest first, at most 8 per topic. Each story has `id`, `topic`,
  `title`, `source`, `published` (epoch seconds), `url`, `image`, `summary` and `status` (`ok` or `thin`).
- `GET /news/qr?id=<id>` returns `image/gif`, a QR of the story's `url` (or its Google link if unresolved), made with
  `qrcode-generator` (MIT, tiny, pure JS: the Worker's one new dependency).

**Failures:**
- A feed that fails is skipped for that run.
- A link that won't decode keeps the Google link, the story is `thin`, and the QR still works on a phone.
- If the whole run fails, the old rows stay.

### TV (launcher, package `com.gathin.tvhome`)

- **`build.gradle`:** resValues `worker_url` and `worker_token`, read from `local.properties` `voice.url` and
  `voice.token`.
- **`NewsFeed.java`** (new, JVM-tested). Parses `/news` JSON into `Story` objects, orders the Home rotation (newest
  first, no topic twice in a row), formats ages ("now", "12 min ago", "3 h ago", "yesterday"), and filters by topic.
- **`NewsLine.java`** (new, the weather line's pattern):
  - fetches `/news` every 30 minutes with `Http.get`, with a 15-second timeout and a 512 KB cap
  - caches the last good reply in the app's files folder, so news shows at once after a reboot and survives the
    Worker being down
  - runs the teaser's 12-second rotation
- **Layouts:**
  - `header_alchemist.xml` gains `navWeather`: a horizontal LinearLayout with an icon and a 14sp temperature, the
    `nav_item_bg` focus and `@style/NavIcon` margins.
  - `activity_main.xml` gains `newsTeaser` (headline, meta and the bars row). The bars are six 2dp Views; the current
    one is a ClipDrawable that fills.
  - `layout-iw` gets the same views.
- **`WeatherLine`:**
  - also sets `navWeather`'s icon and temperature
  - the card starts hidden, and `setExpanded` shows or hides it
  - `MainActivity` wires OK, Back and focus loss on `navWeather`
- **`NewsActivity`** (new, with `activity_news.xml` and `item_news_chip.xml`). The deck as specified above. Pictures
  load through `Http.get` (2 MB cap) on a two-thread pool, decoded down to the panel size. The QR is fetched from
  `/news/qr`. Started from the teaser with an extra `story_id`.
- **`MainActivity`:**
  - `navWeather` wiring
  - the teaser's focus paths (it joins `nearestByX`)
  - hiding the teaser in ambient idle and while the card is open
  - starting and stopping `NewsLine` with the activity
- Without `worker_url` or `worker_token`: no `navWeather` change and no teaser, so news is off.

## Testing

- **JVM** (`launcher/app/src/test`): NewsFeed parsing (a full story, a thin story, a missing field, bad JSON), the
  rotation order, the age strings and the topic filter.
- **Worker:** `node --test` on the pure helpers in `src/news.js`:
  - feed XML to items
  - the decoder's reply to a URL
  - HTML to `og:image`, description and text, using saved fixtures from the spike's pages
  - the thin rule
- **Live:** run `refreshNews` once against the real feeds before the TV build. Check the counts, the share of `ok`
  and `thin` stories, and three summaries read against their articles.
- **TV** (real remote presses where a helper is involved):
  - the weather item opens and closes; the D-pad from every edge
  - the teaser rotates, focus pauses it, Left and Right step, OK opens the deck at that story
  - the deck flips, the topic chips filter, Back returns
  - a thin story, the QR scanned with a phone
  - the Worker unreachable (TV off Wi-Fi): Home keeps the cached stories
- The repo's Python tests and lint stay green (0 errors).

## Out of scope

Saving stories, notifications, reading stories aloud, per-topic weighting, any personal ranking, and an on-TV
article reader.

## Amendment, 12 Nov: the TV reads Google, the Worker summarises

Google News answers every request from Cloudflare's servers with a 503 "Sorry…" page, though it serves the same
feeds to a home connection. The owner chose to keep Google's topic picks, so the Google part moves to the TV:

- **TV, every 30 minutes:**
  - reads the six feeds and takes the top 8 of each
  - decodes the links of stories it hasn't sent before, at most 10 a round (Google's article page, then
    `batchexecute`; an undecoded link is sent empty)
  - sends them in one `POST /news/ingest`, then GETs `/news`
- **Worker:**
  - `POST /news/ingest` validates and stores new stories as `pending`. Validation: at most 60, a known topic, an id
    of 8 to 400 URL-safe characters, title and source cut to 300 characters, http(s) links under 2,000 characters.
  - A cron every 10 minutes (`*/10 * * * *`, in place of `*/30`) takes up to 10 pending stories, newest first. It
    fetches each article, then summarises it or marks it `thin`, as before.
  - `GET /news` includes `pending` stories, which the TV shows like `thin` ones until their summary arrives.
- Feed parsing and link decoding are Java on the TV (`GoogleNews.java`, JVM-tested). The Worker no longer calls
  Google.
