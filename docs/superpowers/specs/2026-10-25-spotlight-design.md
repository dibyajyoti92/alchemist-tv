# Spotlight — content cards as wallpapers

**Date:** 25 Oct 2026 · **Status:** **parked** (owner, 25 Oct 2026) · **Code:** branch `spotlight` (local)

> **Parked.** Built through plan Task 9 on branch `spotlight` (tasks 1–8 tested; Task 9's menu and sign-in code
> committed, not yet checked on the TV). Not merged; the TV runs `alchemist-tv` without it. To resume: check out
> `spotlight`, get a free TMDB key (the only key strictly needed; YouTube can skip Google sign-in by reading a fixed
> channel list from feeds), then run Task 9's TV checks and the final review. Progress ledger:
> `.superpowers/sdd/2026-10-25-spotlight/progress.md` (git-ignored).
**Target:** OnePlus TV Q1 (`Oneplus_Dosa_IN`), Android TV 11 (API 30), 1920×1080

A new wallpaper feed for the Alchemist TV launcher: full-screen artwork of something worth watching (popular
titles on the streaming apps on this TV, new videos from the owner's YouTube subscriptions), shown as a hero
block on Home with a **Watch** button that opens the title or video in its app.

Reference mockup: `work/mockup/spotlight-layouts.html`, option **A · Hero block** (git-ignored, like the other
renders in `work/mockup/`). The backdrop there stands in for a title's art.

---

## 0. Intent

- **Owner said:** liked the recommendation and marketing cards the stock launcher used to show; wants the same
  thing as a wallpaper option, drawing on YouTube, Netflix and the other apps, with a direct watch link to the
  deepest page each platform allows.
- **What the TV allows (probed on 25 Oct 2026):** the apps publish their rows to Android TV's TvProvider, but
  reading another app's preview channels or Watch Next needs `ACCESS_ALL_EPG_DATA` / `ACCESS_WATCHED_PROGRAMS`
  (`signature|privileged`), which a sideloaded launcher cannot get without root. No app posts recommendation
  notifications. The old cards came from the stock Google launcher and `com.google.android.tvrecommendations`,
  both disabled by the debloat. So the owner's personal Netflix/Prime picks cannot be shown.
- **Owner chose:** popular titles per streaming app in India (not personal) plus the latest videos from their
  own YouTube subscriptions; cards both mixed into the normal rotation and as a source of their own; the hero
  block layout.
- **Success:** with Spotlight on, Home regularly shows a title's art with its name, a one-line synopsis and
  "▶ Watch on <app>"; pressing it opens that title (or video) in the app; the cards refresh by themselves; with
  Spotlight off, Home behaves exactly as today.
- **Audience:** this one TV. Not offered upstream.

## 1. Where it lives

- In the launcher, beside the Tastemaker and Wallhaven feeds (approach chosen over an add-on, which can only
  show module tiles, and over a Mac-side push, which stops when the Mac is off).
- New classes hold the new behaviour; existing classes get small hooks:
  - `Spotlight` — the card model, `spotlight.json` read/write, and the pure rules (mixing, pruning, labels).
    No Android types, JVM-tested.
  - `SpotlightTmdb` — TMDB requests and parsing (titles, backdrops, details).
  - `SpotlightYouTube` — subscription list (Data API), channel feeds (RSS), parsing.
  - `SpotlightLinks` — Wikidata ID lookup and building each card's launch `Intent`.
  - `YouTubeSignIn` — OAuth device flow and token refresh.
  - Hooks: `TastemakerSync` (runs the Spotlight sync on its worker), `WallpaperSources` (the `sp-` prefix and
    the Content only source), `WallpaperPlayer` (mixing and telling Home when a card is shown), `MainActivity`
    (hero block, Watch button, menu rows).
- No new permissions (the fork already has `INTERNET`). No new dependencies: JSON via `org.json`, RSS via the
  platform `XmlPullParser`, HTTP via the existing `Http` helper.

## 2. Content sources

### 2.1 Streaming apps (TMDB)

- For each app — Netflix, Prime Video, JioHotstar, SonyLIV — TMDB `discover/tv` and `discover/movie` with
  `with_watch_providers=<id>`, `watch_region=IN`, `sort_by=popularity.desc`. Provider ids are confirmed against
  TMDB's `watch/providers` list for region IN during implementation, not hard-coded from memory.
- Keep the top **3 per app** across TV and movies, skipping titles without a backdrop or English overview, and
  any title already kept for another app.
- Per card: backdrop (`w1280`), title, year, first genre, season count for series, overview cut to one
  sentence (max 160 characters).
- Label: **POPULAR ON NETFLIX** (top of the list), or **NEW ON NETFLIX** when first aired/released in the last
  30 days. No numeric rank: TMDB popularity is not the app's own chart.

### 2.2 YouTube (owner's subscriptions)

- Subscription list: YouTube Data API `subscriptions.list?mine=true` (OAuth, scope `youtube.readonly`),
  refreshed at most once a day, cached as channel ids.
- New videos: each channel's public feed `https://www.youtube.com/feeds/videos.xml?channel_id=<id>` (no API
  quota). Keep the **8 newest** videos published in the last 7 days across all channels, at most 2 per channel.
- Per card: thumbnail `maxresdefault.jpg` (fallback `hqdefault.jpg`), video title, channel name, published age
  ("2 days ago").
- Label: **NEW FROM <CHANNEL>**.

## 3. Watch links

| Card | Watch opens | How |
|---|---|---|
| YouTube | The video | `ACTION_VIEW` `https://www.youtube.com/watch?v=<id>`, package `com.google.android.youtube.tv` |
| Netflix | The title page | Netflix ID from Wikidata (P1874, matched by TMDB id P4947 movie / P4983 series); `ACTION_VIEW` `https://www.netflix.com/title/<id>`, package `com.netflix.ninja` |
| Prime Video | The title page | Prime Video ID from Wikidata (property confirmed during implementation); the deep-link form is verified on the TV |
| JioHotstar, SonyLIV, or no ID found | The app's home | `getLaunchIntentForPackage` (`in.startv.hotstar`, `com.sonyliv`, …) |

- Episode-level links are not available from public data; title pages are the deepest link.
- Every link form above is checked on the Q1 before the feature counts as done; a form that does not work
  falls back to opening the app.
- A Watch press whose app is missing or whose intent cannot be resolved shows a short toast ("Netflix isn't
  installed") and stays on Home.

## 4. Storage and refresh

- Card pictures are `sp-<source>-<id>.jpg` in the theme's `wallpapers/` folder (same folder and decode path as
  `tm-`/`wh-`), re-encoded as JPEG at 1920 wide, quality 85.
- Card text and links live in `wallpapers/spotlight.json`: one entry per file with label, title, meta line,
  synopsis, app package, link and fetch time. Written atomically (temp file, then rename).
- At most **20 cards** (12 streaming, 8 YouTube; ~10 MB). Each sync drops cards that left the lists and
  YouTube videos older than 7 days, deleting their files.
- The sync runs on `TastemakerSync`'s single worker, on the same 6-hour schedule, only when Spotlight is on
  (Content only chosen, or the Content cards toggle on) and the keys exist. It respects the existing free-space
  check (200 MB) and bumps the same `revision` so Home rescans.

## 5. Wallpaper options

The hold-OK menu on the header's refresh button gains:

- **Content only** — a fourth source next to Tastemaker, Wallhaven and Both: the rotation plays only `sp-`
  files. With no card cached yet, it falls back to the Tastemaker/Wallhaven pictures (as `filter` already does
  for an empty feed), so Home never goes blank.
- **Content cards: on / off** — with any other source, every **third** wallpaper is a card (two normal pictures,
  then one card). Timed changes and refresh-button presses both count. The counter is kept in the rotation
  preferences so it survives restarts. Hidden while Content only is chosen.
- **Sign in to YouTube** / **Sign out of YouTube** — see §6.
- NSFW mode is unchanged and never mixes with cards: cards are always SFW and NSFW pictures never get a
  hero block.
- Rows appear only when the needed key exists (§7), like the Wallhaven rows today.

## 6. YouTube sign-in

- OAuth 2.0 device flow for "TVs and limited input devices": the launcher requests a code, shows a dialog
  "Go to google.com/device and enter **ABCD-EFGH**", polls until the owner approves, then stores the refresh
  token in the app's private preferences (never in files the theme or backups copy).
- Access tokens are refreshed as needed; a revoked or expired refresh token clears the sign-in and the menu
  shows **Sign in to YouTube** again. Signed out, YouTube cards stop and existing ones are removed at the next
  sync; streaming cards continue.

## 7. Setup and keys (git-ignored `launcher/local.properties`)

| Key | What | Without it |
|---|---|---|
| `tmdb.key` | TMDB v3 API key (free account) | No streaming cards |
| `youtube.client_id`, `youtube.client_secret` | Google Cloud OAuth client, type "TVs and Limited Input devices", YouTube Data API v3 enabled | No YouTube sign-in or cards |

Read in `build.gradle` as `resValue` strings, exactly like `wallhaven.key`. With neither key, no Spotlight row
appears and nothing new runs. The implementation plan includes step-by-step console instructions for both keys.

## 8. Home while a card is shown

- The player tells `MainActivity` whether the picture on screen is a card (and which). While it is:
  - The date and greeting are hidden and the hero block shows in their place, matching mockup A: label (app
    name in its brand colour), title (large), meta line, one-sentence synopsis, and a **▶ Watch on <app>**
    button.
  - A left-to-bottom scrim keeps the text readable on bright art.
  - The minute tick's greeting update does not bring the greeting back over the hero block.
- **Focus:** Up from the dock lands on Watch; Down from Watch returns to the dock tile it came from; Up from
  Watch goes to the header as Up from the dock does today. OK on Watch fires the link (§3).
- While Watch has focus the wallpaper does not rotate; it resumes when focus leaves.
- When the next normal picture shows, the hero block fades out and the date and greeting fade back.
- The bottom-right caption ("from wallhaven") is hidden while a card is shown; the label carries the source.

## 9. Errors and limits

- Network or API failures leave the current cards in place and retry at the next scheduled sync; nothing is
  shown to the owner unless they asked (as with Wallhaven's "Fetch new wallpapers").
- A card whose file fails to decode is dropped from `spotlight.json` at the next sync.
- TMDB titles can be popular yet not streaming on the app on the day (catalogues change); the card still opens
  the app, at worst on its home or a "not available" page.
- API usage stays tiny: about 10 TMDB and up to 25 Wikidata requests per sync, one Data API call per day
  (1 unit), RSS for the rest.

## 10. Testing

- **JVM unit tests** (`launcher/app/src/test/java/com/gathin/tvhome/`):
  - TMDB discover and details parsing; the 3-per-app pick with de-duplication; label choice (popular vs new).
  - YouTube RSS parsing; the 8-newest / 2-per-channel / 7-day pick.
  - `spotlight.json` round trip and pruning.
  - The every-third mixing counter; Content only fallback; `sp-` acceptance in `WallpaperSources`.
  - Link building for each app, including the fallback to the app's home.
- **On the Q1:** Watch for one card of each app opens the expected page; D-pad from every edge with a card up;
  sign-in, sign-out and token refresh; Spotlight off leaves Home unchanged; existing tests and the launcher unit
  suite stay green.

## 11. Out of scope

YouTube trending; title logo artwork instead of text; apps beyond the four plus YouTube; per-app switches;
personal Netflix/Prime recommendations (not possible without root); anything offered upstream.

## 12. Rollback

Turn Content cards off and pick another source: no cards play and the sync stops. Removing the keys from
`local.properties` and reinstalling removes every Spotlight row. The feature is one revertable set of commits on
`alchemist-tv`.
