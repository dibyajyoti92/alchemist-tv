# Alchemist TV — design

**Date:** 23 Oct 2026 · **Status:** awaiting owner review · **Branch:** `alchemist-tv`
**Target:** OnePlus TV Q1 (`Oneplus_Dosa_IN`), Android TV 11 (API 30), firmware RTM5.220609.299, 1920×1080, ~2 GB RAM

A personal fork of the CleanYourTV launcher (`com.gathin.tvhome`) that turns Home into "Alchemist TV": the
Alchemist wordmark, a glass dock, a "switch to" row for the HDMI devices, live weather, and full-screen
wallpapers fed live from the Alchemist Tastemaker gallery.

Reference renders (1920×1080, real wallpaper, wordmark and app banners): `work/mockup/layout.png` (resting,
YouTube focused) and `work/mockup/layout-pill-focus.png` (focus on the PlayStation pill). Source:
`work/mockup/index.html`. `work/` is git-ignored; the renders are the visual contract.

---

## 0. Intent

- **Owner said:** keep everything done so far (debloat, the working launcher, remote behaviour, Live TV);
  adopt the mockup layout; brand it with the Alchemist wordmark; replace the tagline with "Welcome Back!";
  icons on the input pills; a frosted gradient focus with animation; dock order YouTube › Netflix ›
  JioHotstar › Prime Video › Spotify; wallpapers fetched live from Tastemaker so new submissions join the
  rotation by themselves; weather for Bengaluru.
- **Success:** pressing Home on the Q1 shows the layout in the renders over a Tastemaker picture; a piece
  added to Tastemaker appears on the TV within a day without touching the TV; nothing that works today
  stops working.
- **Audience:** this one TV. No settings UI for the new features beyond config keys; no public release.

## 1. Where it lives

- Branch `alchemist-tv` of this clone. Same `applicationId` (`com.gathin.tvhome`) and signing key, so the
  build installs over the launcher already on the TV with `launcher/build-and-install.sh` (`STOCK_LAUNCHER=none`,
  since the stock launcher is already disabled and Home already belongs to this app).
- New behaviour lives in new classes; existing files get small hooks only, so upstream fixes can still be
  merged. Each new behaviour sits behind a config key in `config.xml` that is **on in this fork**.
- Manifest gains one permission: `android.permission.INTERNET`. Nothing else. The upstream "no network"
  rule is deliberately broken here; this fork is not offered back upstream.
- APK size gate (480 KB) is upstream's; the fork keeps an eye on it but may exceed it for the bundled
  first wallpaper (see §4).

## 2. Layout

Matches the renders. Coordinates are for 1920×1080; everything uses dp so it scales.

| Region | Content | Source |
|---|---|---|
| Top-left | Alchemist wordmark (white, 30 px tall) + spaced "TV" | `public/brand/wordmark/alchemist-wordmark.svg` from the Alchemist Inc repo, converted to a VectorDrawable with fill `#FFFFFF` |
| Top-right | `home` (underlined, current), `apps`, search icon, settings icon, weather (icon + °C), 24-hour clock | New header layout replacing the big clock/greeting block and the pills |
| Hero | Small spaced greeting (GOOD MORNING / AFTERNOON / EVENING, existing logic) above "Welcome Back!" in large light type | Replaces `dock_title` (focused app name) |
| Dock | 5 tiles, glass band: YouTube, Netflix, JioHotstar, Prime Video, Spotify | Existing dock with `columns 5`, `dock_glass`, `dock_apps` in this order; Spotify is skipped until installed (`fill_dock` false so no stranger fills the slot) |
| "Switch to" row | One pill per connected/named input + Live TV last | `TvInputManager` list the Inputs menu already builds; label = the user's custom input label |
| Bottom-right | Caption of the current wallpaper: `from the tastemaker · <title>` | Existing `wallpaper_captions` mechanism |

**Pill icons** (picked from the input's label, case-insensitive): contains `playstation`, `ps5`, `ps4`,
`xbox`, `switch` → controller; contains `fire`, `stick`, `chromecast`, `roku` → streaming stick; Live TV row →
TV; anything else → HDMI connector. Icons are VectorDrawables (Tabler outline set, MIT).

**Which inputs get a pill:** inputs with a custom label (Fire TV Stick, PlayStation 5 today) plus Live TV.
Unlabelled ports (HDMI 2/ARC, HDMI 4, AV) stay in the Inputs menu only. At most 4 pills.

**Navigation (D-pad):**
- Top bar ⇄ dock ⇄ switch row with Up/Down; Left/Right within a row; ends don't wrap or fall through.
- Default focus on Home start: first dock tile (YouTube). Last focused tile is remembered (existing behaviour).
- `home` is a no-op focus target (already here). `apps` opens the full app grid (the existing App library
  dialog, `app_library` on). Search fires `Intent.ACTION_ASSIST` / `SearchManager` web-search intent handled by
  Google Assistant (`com.google.android.katniss`); falls back to the Play Store search if unresolved.
  Settings keeps today's behaviour (short press TV Settings, hold OK launcher menu).
- The scrolling app grid below the dock is removed from Home; it lives behind `apps`.
- The remote's Input key keeps opening the system input switcher as today.

## 3. Focus effects

- **Dock tile:** 4 px lavender outline (`#E8E0FF` at 95 %) offset 4 px, soft violet glow (`#A88CFF` at ~45 %),
  scale 1.0 → 1.04. Existing glass highlight motion, `focus_overshoot` off.
- **Pill (resting):** white 8 % fill, 1 px white 20 % border, fully rounded.
- **Pill (focused):** 115° gradient `#D6C4FF`@85 % → `#9676FF`@70 % → `#5C46D2`@55 % → white@30 %, 2 px
  lavender ring, violet glow underneath, scale 1.0 → 1.08 with a spring (damping ~0.7, ~220 ms).
  A one-shot highlight sweep (a 30 % white band moving left → right across the pill, 400 ms) each time it
  gains focus.
- **No live blur.** `RenderEffect` blur needs API 31; the Q1 is API 30. "Frosted" = translucent gradient +
  bright 1 px top edge, as in the renders. `reduced_motion` (existing key) turns the spring and sweep off.

## 4. Tastemaker wallpapers

**Source.** Supabase REST on the Alchemist Inc project, public (anon/publishable) key — the same key the
website ships to every visitor; RLS already allows anon `select` on `tastemaker_pieces` where
`status = 'live'`.

```
GET https://vxnyfjdakstaphslpohr.supabase.co/rest/v1/tastemaker_pieces
    ?select=id,title,kind,width,height,original_url&status=eq.live
apikey: <publishable key>   Authorization: Bearer <publishable key>
```

`original_url` is site-relative (`/media/tastemaker/...`); prefix `https://alchemistinc.in`.
Measured 23 Oct: 92 live pieces, 84 images, 32 landscape; list 34 KB in 1.3 s; originals ~5 MB PNG in ~4 s.

**Filter.** `kind = image` and `width / height ≥ 1.3`. Portrait, square and video pieces are skipped.

**Sync (`TastemakerSync`, new class).**
1. Trigger: Home `onResume`, if the last successful sync is older than 6 h (time kept in the launcher's
   `SharedPreferences`). One sync at a time; runs on a single background thread; never blocks the UI.
2. Fetch the list (15 s timeout). On any failure: stop, keep everything, retry on the next trigger.
3. Diff by piece `id` against files `wallpapers/tm-<id>.jpg`:
   - new id → download original (60 s timeout, ≤ 20 MB) → decode with `inSampleSize` so the short side is
     ≥ 1080 → centre-crop to 16:9 → scale to 1920×1080 → JPEG q85 → write `tm-<id>.jpg.part`, rename on success.
   - id no longer live → delete its file.
   - At most 10 downloads per sync, newest pieces first. If a sync stopped at that cap (more new
     pieces were waiting), the next Home `onResume` may sync again at once instead of waiting 6 h, so the
     first fill (32 today) finishes within a few Home visits; after that, new submissions arrive within 6 h.
4. Rewrite `wallpapers/captions.txt` (`tm-<id>.jpg<TAB><title>`) for all cached pieces.
5. Cap: 100 files (the player's limit); oldest by piece date dropped first.
6. The rotation picks up the folder as it already does (`WallpaperPlayer`).

**Playback settings:** `wallpaper: true`, `wallpaper_rotation_minutes: 30`, `wallpaper_order: shuffle`,
`wallpaper_dim: 25`, `wallpaper_captions: true`, `ambient_glow: false` (the picture is the colour).

**First run.** The owner's GPT test image (`~/Downloads/wallpapers/ChatGPT Image Oct 23, 2026, 05_59_43 PM.png`,
1672×941) is bundled as `wallpaper.jpg` (1920×1080, ~300 KB) — the existing fallback when the collection is
empty — so Home is never blank before the first sync.

**Network use:** one list call per 6 h while the TV is used, plus ~5 MB per new piece. No other calls.

## 5. Weather

- `WeatherLine` (new class): Open-Meteo `current=temperature_2m,weather_code` for Bengaluru
  (`latitude 12.9716`, `longitude 77.5946` — existing config keys), no key, no account.
- Fetch on Home `onResume` if older than 30 min, then every 30 min while Home is visible; stop in `onPause`.
- Shows a condition icon (clear / clouds / rain / storm / fog from the WMO code) and `27°`. On failure keep
  the last value for up to 3 h, then hide the weather item (the clock stays).
- Replaces the Weather add-on from the earlier plan; nothing extra to install.

## 6. Config keys added (fork only, on in `config.xml`)

| Key | Value here | Off means |
|---|---|---|
| `alchemist_header` | true | upstream header (clock, greeting, pills) |
| `hero_text` | `Welcome Back!` | upstream focused-app title |
| `switch_row` | true | no switch-to row; app grid below the dock as upstream |
| `tastemaker_sync` | true | no network calls for wallpapers |
| `weather_line` | true | no weather calls, no weather item |

Plus existing keys set as in §2–§4 (`columns 5`, `dock_apps`, `fill_dock false`, `dock_glass`, `app_library`,
wallpaper keys, `latitude`/`longitude`).

## 7. Errors and limits

| Situation | Behaviour |
|---|---|
| No internet / Supabase or site down | Keep current wallpapers and last weather; retry next trigger |
| Malformed JSON, missing fields | Skip that piece / that sync; never crash Home |
| Image too big, undecodable, out of memory | Skip that piece, log once, continue |
| Disk low (< 200 MB free) | Skip downloads this sync |
| Piece removed from Tastemaker | File deleted on next sync |
| Input renamed or unplugged | Row rebuilt from `TvInputManager` on resume and on its callback (existing) |
| Spotify not installed | Dock shows 4 tiles until it is |

## 8. Testing

- **JVM unit tests** (`launcher/app/src/test/...`): landscape filter; 16:9 centre-crop rectangle math; sync
  diff (new / removed / unchanged ids, cap of 10 downloads, 100-file cap); relative URL → absolute;
  pill icon choice from labels; WMO code → icon; JSON parsing with missing fields.
- **On the TV:** screenshots of Home resting, focus on each pill, top bar, `apps`; D-pad from every edge;
  first sync fills `wallpapers/` (`ls` over ADB) and captions show; force a failure (wrong host in a debug
  build) and confirm Home is unchanged; reboot and confirm Home, wallpapers and weather come back.
- **By the owner on the real remote:** Home, Input, mic, app buttons, the switch row actually switches to
  the PlayStation and Fire TV Stick.

## 9. Out of scope

Portrait/square/video pieces; any change to the Alchemist Inc website or its database; a settings screen
for the new keys; upstream contribution; other TVs; Spotify installation (owner does it from Play Store).

## 10. Rollback

- Back to the stock-style launcher: `git switch main` in this clone, rebuild, `STOCK_LAUNCHER=none
  launcher/build-and-install.sh` — same package, installs over.
- Back to the factory home: `TV_HOST=<tv ip> tools/tv.py 'pm enable com.google.android.tvlauncher'`, then
  pick it as Home; the debloat lists undo with `tools/restore.sh work/batch1-ads-telemetry.txt` and
  `work/batch2-unused-apps.txt`.
