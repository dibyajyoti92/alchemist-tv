# Alchemist TV: setting up another OnePlus TV

This branch (`alchemist-tv`) is a fork of [cleanyourtv](https://github.com/Gathin23/cleanyourtv) with the Alchemist launcher.
It was built and tested on a **OnePlus TV Q1** (`Oneplus_Dosa_IN`), Android TV 11, firmware RTM5.220609.299.
These are guidelines, not a script. Probe the new TV first and adapt where it differs.
`AGENTS.md` and `PROMPT.md` hold the safety rules; they still apply.

## 0. What the laptop needs

- **Python 3:** `python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt`
- **To build the launcher:** JDK 17 and the Android SDK (platform 34, build-tools 34.0.0).
  - On a Mac: `brew install openjdk@17 android-commandlinetools`.
  - Then: `sdkmanager "platforms;android-34" "build-tools;34.0.0"`.
  - Export `JAVA_HOME` and `ANDROID_HOME` before building.
- The scripts are bash. On Windows, use Git Bash or WSL, or the PowerShell twins in `tools/`.

## 1. Connect and check it's the same TV

1. On the TV, go to Settings → Device Preferences → About and press OK on Build seven times.
2. Then, in Developer options, turn on **USB debugging** and **Network debugging**.
3. Find the TV's IP. Then run `TV_HOST=<tv ip> tools/venv/bin/python -I tools/tv.py --probe`.
   Accept "Allow USB debugging?" on the TV.
4. Compare the model, Android version and firmware with the ones above.
   - Same: the lists and notes here should hold.
   - Different (another OnePlus model, an older firmware): read `examples/oneplus-tv-*` and check package by package.
5. Back up before changing anything, as `PROMPT.md` describes, into `backup/`.

## 2. Debloat (ask the owner)

- `alchemist/q1-batch1-ads-telemetry.txt`: ads, telemetry and OnePlus extras. Safe on the Q1.
- `alchemist/q1-batch2-unused-apps.txt`: apps the first owner didn't use. **Go through it with the new owner.**
  Drop any line they want to keep.
- Run each list with `TV_HOST=<tv ip> tools/disable.sh <list>`, then reboot and screenshot.
  Undo with `tools/restore.sh <list>`.
- Optional speed tweaks:
  - `settings put global window_animation_scale 0.5`
  - `settings put global transition_animation_scale 0.5`
  - `settings put global animator_duration_scale 0.5`

## 3. Make it theirs before building

Edit `launcher/app/src/main/res/values/config.xml`:

- `latitude`, `longitude` and `weather_place`: their city. The weather and the times of day use them.
- `greeting_name`: their name, or leave it empty.
- `hero_text`: the welcome line.
- The quick-switch row reads the TV's own HDMI inputs, so it needs no change.

`launcher/local.properties` is git-ignored and holds private keys. Everything works without it:

| Key | Without it |
|---|---|
| `wallhaven.key` | Wallpapers come from Tastemaker only (no Wallhaven feed) |
| `nsfw.pin` | No NSFW wallpaper mode |
| `voice.url`, `voice.token` | No news headline or news deck. Weather still works. They point at the first owner's Cloudflare Worker, which pays for the Claude summaries, so only add them with that owner's agreement |

## 4. Build and install

```
export JAVA_HOME=... ANDROID_HOME=...
TV_HOST=<tv ip> STOCK_LAUNCHER=none launcher/build-and-install.sh
```

- On the Q1 the stock Home is `com.google.android.tvlauncher`.
- `STOCK_LAUNCHER=none` leaves it enabled and makes this launcher Home. That's the safe first run.
- Disable the stock Home only after this launcher is confirmed as Home.
- After installing:
  - **Now Playing card:** `tools/tv.py 'cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener'`
  - **Remote keys:** check them with a press on the real remote, not an injected key.
- The APK is signed with the building laptop's debug key. A build from another laptop won't install over it.
  Uninstall first, with `pm uninstall com.gathin.tvhome` for this launcher only. Home falls back to the stock launcher.

## 5. Things learned on the first Q1

- **Check the TV yourself over ADB; don't ask the owner to look.**
  - Read the real Settings screen with screenshots or `uiautomator dump`.
  - On this firmware, `settings list global` can be stale. Example: it said Dolby processing was off while the screen said On.
- **Never send keys while an HDMI input is in front.** They go to the console or box via CEC.
  - Check first with `dumpsys activity activities | grep mResumedActivity`.
  - `com.oneplus.tv.android.livetv` in front means an input is showing.
  - Screenshots come back empty on HDMI inputs. Use `uiautomator dump` to read an overlay.
- **Cold start wakes the PS5:** the firmware opens Live TV on HDMI 1 at boot. It couldn't be fixed from the launcher, so it was left alone.
- **Optical soundbar fading:** turn off Sound → Dolby Atmos → Dolby Audio Processing and Dialogue Enhancer.
- **Close ADB at the end:**
  1. Turn USB and Network debugging off, revoke authorisations and reboot.
  2. Check that `tools/adb-closed.py <tv ip>` reports the port closed.

## 6. Redesign later

Get the clean install working first. Theme and layout changes come after.
- Switches go in `config.xml` (see `themes/README.md` for the keys).
- Specs and plans for the existing features are in `docs/superpowers/`.
