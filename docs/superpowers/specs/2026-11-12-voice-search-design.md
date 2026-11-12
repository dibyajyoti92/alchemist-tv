# Voice search — say what you feel like watching

**Date:** 12 Nov 2026 · **Status:** awaiting owner review · **Branch:** `alchemist-tv` (code on a feature branch)
**Target:** OnePlus TV Q1 (`Oneplus_Dosa_IN`), Android TV 11 (API 30)

The owner presses the header's search button, says what they feel like watching in their own words, and Home shows
a reply and a row of real titles with IMDb ratings; OK opens one in the app they pay for. The search engine is a copy
of a friend's open-source build (github.com/atulkhola/non-annoying-tv, GPL-3.0), deployed on the owner's own
Cloudflare account with the owner's own Anthropic and Movie of the Night keys.

---

## 0. Intent

- **Owner said:** wants the friend's natural-language voice search "implemented in the same way"; the friend's
  Cloudflare Worker code on the owner's own Cloudflare account; the owner's own Anthropic API key and existing Movie
  of the Night key; the mic as a launcher button (the remote's mic keeps opening Google Assistant); results in the
  Alchemist look, not the friend's design.
- **Success:** from Home, 🔍 → speak "something like Dark but lighter" → within a few seconds Home shows what it
  understood, a one-line reply and a row of titles with ratings; OK on one opens it in Netflix, Prime Video or
  JioHotstar; Back returns Home. Everything else on Home behaves as today.
- **Facts (probed 12 Nov 2026):** Google Assistant (`com.google.android.katniss`) is installed and enabled and is the
  system speech recogniser; `android.speech.action.RECOGNIZE_SPEECH` resolves to its `VoiceInputActivity`, which
  returns the text to the caller, so the launcher needs no microphone permission. Stremio is not installed.
- **Audience:** this one TV. The launcher fork is not offered upstream.

## 1. Where it lives

- **Worker:** a copy of the friend's `worker/` and the scripts it needs (`setup_cloud.sh`, `push_taste.sh`,
  `fill_catalog.sh`, `add_note.sh`) plus `.env.example`, `taste.example.md`, `LICENSE` and his `README.md`/`SETUP.md`
  for reference, in `OnePlus TV Modding/voice-worker/` — beside the launcher, not inside the MIT launcher repo. It is
  its own git repository (local; pushing it is the owner's call). `.env` and `taste.md` are git-ignored there.
- **Launcher:** new classes for the Worker client, the stream parser and the results screen; a hook on the header's
  search button. Same app id and signing; installed with `launcher/build-and-install.sh`.
- No new Android permissions (INTERNET is already held). No new dependencies: HTTP via `HttpURLConnection` (the
  friend's app uses OkHttp; the launcher does not add it), JSON via `org.json`.

## 2. The Worker

- Deployed unchanged except configuration: `COUNTRY=in`, `SERVICES=netflix,prime,hotstar,sonyliv` (SonyLIV is in
  its `NICE` table; confirm its Movie of the Night catalogue id during setup), `CATALOGS` to match.
- Setup follows the friend's `SETUP.md` steps 1, 2, 3, 4 and 5 (tools, keys, taste, cloud, catalogue); step 6 (his TV
  app) is skipped. The owner pastes `ANTHROPIC_API_KEY` and `MOTN_KEY` into `.env` themselves; they never pass
  through chat or logs. `setup_cloud.sh` generates `APP_TOKEN` and records `WORKER_URL`.
- The taste file comes from a short conversation with the owner, written to `taste.md` following
  `taste.example.md`, read back, then pushed with `push_taste.sh`.
- Models as in his code: `claude-haiku-5-5` to understand, `claude-opus-5-5` to pick. Costs land on the owner's
  Anthropic account; filling the catalogue uses Movie of the Night quota once (his script is safe to re-run).
- Cloudflare plan: start on the free plan; his README suggests the paid Workers plan for daily use — the owner's
  call if limits are hit.

## 3. Starting a search

- The header's search button (`navSearch`), which today opens the system search/assistant, starts voice search:
  `startActivityForResult(RECOGNIZE_SPEECH)` with `LANGUAGE_MODEL_FREE_FORM` and prompt "What do you feel like
  watching?". The recogniser's top result is the request.
- **Hold OK** on the search button keeps today's behaviour (`openSearch()`), so Google Assistant is one hold away.
- No result (cancelled, nothing heard) returns to Home with nothing else happening.
- The remote's mic button is unchanged.

## 4. Talking to the Worker

- `POST <WORKER_URL>/ask` with `Authorization: Bearer <APP_TOKEN>` and `{"text": "<words>"}` (trimmed, max 600
  characters, as the Worker allows). The answer is NDJSON, one object per line, read as it arrives:
  - `understood` — ignored (internal).
  - `heart` — the words that carry the request; shown highlighted in the echo of what was said.
  - `line` — up to three short "what I'm doing" lines, shown one after another while searching.
  - `reply` — one sentence back; replaces the lines.
  - `pick` — one title as it is ready; appended to the row.
  - `picks` — the final list; replaces the row (same order, de-duplicated by `id`).
  - `error` — `message` shown as the failure state.
- A pick object's fields used: `id`, `title`, `type`, `year`, `rating` (IMDb), `why`, `poster`, `backdrop`, and
  `open: {service, link, subscribed}`. Unknown fields are ignored; a pick without a title is skipped.
- `WORKER_URL` and `APP_TOKEN` come from git-ignored `launcher/local.properties` (`voice.url`, `voice.token`) as
  `resValue` strings, like the Wallhaven key. Without them the search button keeps today's behaviour.
- Timeouts: 10 s to connect, 30 s between lines. Network or HTTP errors show the failure state.

## 5. The results screen (Alchemist style)

- A full-screen activity over Home's current wallpaper (dimmed), in the launcher's type and glass styling:
  - Top left: the request in quotes, with the `heart` words in full white and the rest dimmed.
  - Below it: the current `line` (fading between lines), then the `reply` sentence once it arrives.
  - A horizontal row of poster cards (2:3 posters, 200dp tall): title, year · ★ rating, and the one-line `why`
    under the focused card. The focused card scales up with the launcher's glass highlight; Left/Right move through
    the row; the row scrolls.
  - A title whose `open.subscribed` is false carries a small "Not on your apps" tag.
- **OK on a card:** `ACTION_VIEW` on `open.link` with the service's package (`netflix` → `com.netflix.ninja`,
  `prime` → `com.amazon.amazonvideo.livingroom`, `hotstar` → `in.startv.hotstar`, `sonyliv` → `com.sonyliv`); if that
  intent doesn't resolve, the app's launch intent; if the app is missing or the title is not subscribed, a short
  message ("Not on your apps" / "<App> isn't installed") and nothing else.
- **Back:** returns to Home. **Failure state:** a plain message ("Couldn't reach the search — check the internet") and
  a focused "Try again" button that resends the same words.
- While searching, a slim progress shimmer under the lines; the first poster takes focus when it arrives.

## 6. Errors and limits

- Missing configuration → today's search behaviour, nothing new runs.
- Posters load off the main thread, downscaled; a failed poster shows the title on a plain card.
- The Worker's own errors (no key, quota) arrive as `error` lines and are shown as-is (they are plain sentences).
- The access token is baked into the APK, as in the friend's build; the APK is not shared.

## 7. Testing

- **JVM unit tests:** the NDJSON parser (each stage, unknown stages, malformed lines, a pick without a title, `picks`
  replacing streamed picks with de-dup), the request body builder (trim, 600-char cap, JSON escaping), the service →
  package map, and the "heart" highlight span ranges.
- **Worker:** `wrangler tail` while a test search runs; `/ask` answered with a curl using the token.
- **On the Q1 with the owner:** 🔍 → speak → results stream in; OK opens a Netflix, a Prime and a JioHotstar title;
  a not-subscribed title shows its tag and message; Back returns Home; hold OK on 🔍 opens Assistant; Wi-Fi off →
  failure state and Try again; existing tests and lint stay green.

## 8. Out of scope

The friend's personalised home rows (`/feed`), memory notes from other devices, trailers, Stremio, the remote's mic
button, and changes to his Worker beyond configuration.

## 9. Rollback

Remove `voice.url`/`voice.token` from `local.properties` and reinstall: the search button is back to today's
behaviour. The Worker can be deleted from Cloudflare with `wrangler delete`.
