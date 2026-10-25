# Home extras — Now Playing, live input dots, ambient idle

**Date:** 25 Oct 2026 · **Status:** awaiting owner review · **Branch:** `alchemist-tv` (code on a feature branch)
**Target:** OnePlus TV Q1 (`Oneplus_Dosa_IN`), Android TV 11 (API 30), 1920×1080

Three additions to the Alchemist TV Home: a Now Playing card in the hero spot while music plays, a green dot on the
switch-row pills of HDMI devices that are on, and an idle mode that fades Home to the wallpaper with a large clock,
weather and the playing track.

---

## 0. Intent

- **Owner chose:** Now Playing in the hero spot with transport buttons; a green dot only while a device is on;
  an idle screen with the current wallpaper, a big clock and date, weather and now playing.
- **Success:** with Spotify playing, Home shows the track with working ⏮ ⏯ ⏭; turning the PS5 on puts a green
  dot on its pill within moments and turning it off removes it; leaving Home untouched for 5 minutes shows the
  ambient screen, and any key brings Home back without acting on it.
- **Probed on the Q1 (25 Oct 2026):** media sessions are published (Netflix, Prime, Bluetooth seen in
  `dumpsys media_session`); HDMI-CEC sees the PlayStation 5 on HDMI 1 and the Fire TV Stick on HDMI 3, and Android
  exposes their state through `TvInputManager` (CEC-device inputs `…/HDMI100008`, `…/HDMI300004`). At probe time
  CEC said both were in standby while `TvInputManager` reported the Fire TV Stick as connected (on) — to settle on
  the TV. The launcher's idle clock (`home_idle_clock_minutes`, `ClockActivity`) exists and is off (0).
- **Audience:** this one TV; not offered upstream.

## 1. Where it lives

- Branch off `alchemist-tv`; same app id and signing, installed with `launcher/build-and-install.sh`.
- New classes hold the new logic; `MainActivity` gets hooks. Pure rules are Android-free and JVM-tested.
- One new manifest component: a `NotificationListenerService` (`MediaListener`) that exists only so the launcher may
  read media sessions. No new permissions in the `<uses-permission>` sense; the listener is enabled once with
  `adb shell cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener` (kept across
  updates). Without it, Now Playing simply never appears.
- No new dependencies.

## 2. Now Playing card

- **Source:** `MediaSessionManager.getActiveSessions(MediaListener component)` plus its sessions-changed listener,
  and a `MediaController.Callback` on the chosen session for metadata and playback changes. Registered while Home
  is resumed, released on pause.
- **Which session:** a session that is `STATE_PLAYING` wins over a paused one; among equals, the most recently
  active (the order `getActiveSessions` returns). Sessions without a title in their metadata, or in `STOPPED`,
  `NONE` or `ERROR`, are ignored. The launcher's own package is ignored.
- **When it shows:** while a chosen session exists. It hides when playback stops or the session goes away.
- **Look (hero spot, like the greeting block above the dock):** album art (from `METADATA_KEY_ALBUM_ART`, else
  `ART`, else `DISPLAY_ICON`; none → the app's icon) as a rounded square at the left; to its right the app name in
  small spaced capitals, the track title (large, one line, ellipsized) and the artist (one line); below them three
  round buttons **⏮ ⏯ ⏭** in the switch-row pill style (white when focused). ⏯ shows ⏸ while playing, ▶ while paused.
  A button the session does not support (from `PlaybackState.getActions()`) is hidden.
- **Focus:** Up from a dock tile → ⏯ (remembering the tile); Left/Right move between the visible buttons and stop at
  the ends; Down → back to the remembered dock tile; Up from a button → the header, as Up from the dock does today.
  OK sends the transport control.
- **The greeting:** hidden while the card is up (the minute tick does not bring it back); it returns when the card
  hides, on the focused dock tile.

## 3. Live dots on the switch-row pills

- A pill for an HDMI input gets a small green dot (the Wi-Fi pill's online green, `#34C759`) at its icon's corner
  while `TvInputManager.getInputState(inputId) == INPUT_STATE_CONNECTED`. No dot for `CONNECTED_STANDBY` or
  `DISCONNECTED`, and none on the Live TV pill.
- The existing `inputCallback` gains `onInputStateChanged`, which refreshes the dots (no polling).
- The existing Sony guard applies: when the TV reports every HDMI port connected, the state is treated as unknown and
  no dots are shown.
- If on the TV the Fire TV Stick reads "on" while it is asleep, that is the TV's report; the spec does not
  second-guess it (noted for the owner).

## 4. Ambient idle

- **When:** after `home_idle_clock_minutes` without input on Home — set to **5** in this fork's `config.xml`. A new
  fork key `home_idle_ambient` (**true** here) chooses the in-Home ambient mode instead of `ClockActivity`;
  `ClockActivity` stays for the system screensaver and when the key is false.
- **What happens:** the header, weather card, dock, switch row, hero/Now Playing block and glass highlight fade out
  (600 ms); the wallpaper stays, dimmed further by a black layer at 35 %, and keeps rotating on its schedule. An
  overlay fades in at the lower left: the time (large, thin), the date, the weather (temperature and condition, from
  what the weather card already shows) and, while music plays, "♪ Track — Artist".
- **Burn-in:** the overlay drifts to a new spot within the lower-left area every minute, as the clock screensaver
  does.
- **Waking:** the first key press (any key, including Back) only wakes Home: the key is consumed, Home fades back
  (300 ms) with focus where it was, and the idle timer restarts. Home leaving the foreground ends ambient mode.
- **Not while:** a popup, dialog or the app library is open (the timer does not fire into them).

## 5. Errors and limits

- Listener not enabled → `getActiveSessions` throws `SecurityException` → caught, Now Playing stays off, logged once.
- A session that dies mid-update is dropped; the card hides.
- Art bitmaps are scaled to the card's size before display; no bitmap is kept after the card hides.
- Ambient mode adds no timers beyond one minute tick it already shares with the clock and greeting.

## 6. Testing

- **JVM unit tests:** the session choice (playing over paused, ignored states, no title, own package); which
  buttons show for a set of `PlaybackState` actions; the pill dot rule (connected only, Sony guard); the ambient
  overlay's drift positions stay inside the allowed area; the now-playing line text.
- **On the Q1 with the owner:** Spotify playing → card with art, buttons work, pausing switches ⏸/▶, stopping hides
  it; PS5 on/off → dot appears/disappears; Fire TV state checked; 5 minutes idle → ambient screen, wallpaper still
  rotates, any key wakes without acting; D-pad from every edge with the card up; existing tests and lint stay green.

## 7. Out of scope

Seek bar or progress; an "Open app" button; Now Playing for apps that pause when Home opens (YouTube, Netflix);
switching inputs automatically; dots on non-HDMI inputs.

## 8. Rollback

`home_idle_ambient` false (or `home_idle_clock_minutes` 0) restores today's idle behaviour; revoking the listener
(`cmd notification disallow_listener …`) turns Now Playing off; the work is one revertable set of commits.
