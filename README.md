<div align="center">

# MikuWatch

**A Shimeji-style Hatsune Miku who lives on top of your Wear OS watch face — and, since v0.6.0, on your Android phone screen too.**

Drag her, fling her, pet her, throw her a leek, and watch her dance to the music playing on your phone — no root required.

[![Sponsor](https://img.shields.io/badge/Sponsor-CaYatur-ea4aaa?logo=githubsponsors&logoColor=white)](https://github.com/sponsors/CaYatur)
[![Platform](https://img.shields.io/badge/Wear%20OS-4%20%7C%205%20%7C%206-4285F4?logo=wearos&logoColor=white)](https://wearos.google.com/)
[![Android](https://img.shields.io/badge/Android%20phones-11%2B-3DDC84?logo=android&logoColor=white)](#android-phones-v060)
[![Language](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Root](https://img.shields.io/badge/Root-Not%20required-2ea44f)](#installation)
[![License](https://img.shields.io/badge/License-MIT-yellow)](LICENSE)
[![Release](https://img.shields.io/badge/Release-v0.7.0-39C5BB)](../../releases/latest)

## Demo

| Walking & Calm Idle | Stealing the Floating Clock |
| :---: | :---: |
| <img src="docs/media/demo-walk.gif" alt="Miku walking and calmly idling on the user's custom watch face" width="240"> | <img src="docs/media/demo-steal.gif" alt="Miku running over to the floating clock and stealing it" width="240"> |
| **Throwing & Chasing the Leek** | **Dancing to Music** |
| <img src="docs/media/demo-leek.gif" alt="A leek flying in, Miku catching it and celebrating" width="240"> | <img src="docs/media/demo-dance.gif" alt="Miku dancing with music notes while music plays" width="240"> |
| **Concert & Glowstick Mode** | **Pomodoro Focus Buddy** |
| <img src="docs/media/demo-concert.gif" alt="Full-screen concert and glowstick mode" width="240"> | <img src="docs/media/demo-focus.gif" alt="Miku sitting quietly with the Pomodoro focus countdown" width="240"> |

</div>

---

## Screenshots

<div align="center">

| Watch face with Miku | Custom watch face with Miku | Full-screen Concert mode |
| :---: | :---: | :---: |
| <img src="docs/media/watchface.png" alt="Miku on the watch face" width="240"> | <img src="docs/media/watchface-custom.png" alt="Miku on a custom watch face" width="240"> | <img src="docs/media/concert.png" alt="Concert and glowstick mode" width="240"> |
| **Clock styles** | **Settings (top)** | **Settings (middle)** |
| <img src="docs/media/clock-styles.png" alt="Floating clock designs, fonts and accent colors" width="240"> | <img src="docs/media/settings-top.png" alt="Settings screen top" width="240"> | <img src="docs/media/settings-mid.png" alt="Settings screen middle" width="240"> |

</div>

> All screenshots and demo GIFs are captured from the app and watch interface on a real Galaxy Watch 7.

---

## Highlights

- **No root, no watch face replacement.** Miku is drawn by an accessibility overlay that sits on top of your existing watch face. Only the small areas around Miku and the floating clock receive touches; everything else passes straight through to Wear OS.
- **Two character styles.** *Shimeji (Chibi 2D)* and *Classic 2D Anime*, each with 13 animated poses. A size slider goes from tiny to filling a phone screen, next to the fixed sizes Small to Giant.
- **Real physics.** Drag Miku to carry her, flick to throw her, and she bounces off the round screen edge.
- **Interactive Leek toy.** Throw a leek and then grab it, drag it around and keep it away from Miku while she chases it and jumps to catch it. Fling it and it bounces around the screen; when you let go, Miku catches it and celebrates.
- **Music dance from your phone or watch.** Detects active media sessions (`MediaSession`) in real time, so Miku dances with notes whenever music plays on your paired phone or on the watch itself, and stops when you pause.
- **Round-screen settings UI** with custom vector icons and tap-to-open selection lists.

## Features

### Switching Miku on and off (v0.7.0)
The **Show Miku** switch at the top of the settings screen turns everything off and on. While it is off, Miku, the floating clock, the leek, effects, sensors, vibrations and all reactions stop completely; the accessibility service stays enabled but idle, so switching back on is instant and needs no trip to the system settings. The choice survives screen wake, app restarts and reboots.

Quick ways to flip it without opening the settings:

| Where | How |
| --- | --- |
| Watch: tile | Add the **Miku On/Off** tile and tap **Turn off** / **Turn on** |
| Watch: app list or button | Open **Miku On/Off** from the app list. On a Galaxy Watch you can also assign it to a double press of the Home key in the watch settings |
| Phone: Quick Settings | Edit the Quick Settings panel and add the **Miku** tile |
| Phone: app icon | Hold the Miku Watch icon and pick **Miku On/Off** |
| Automation apps | Start the activity `com.cayadev.mikuwatch/.ToggleActivity` with action `com.cayadev.mikuwatch.action.SHOW`, `.HIDE` or `.TOGGLE` |

> The companion AOD watch face draws its own sleeping Miku in always-on display. To hide her there too, customize the watch face and set **AOD Sleeping Miku** to *Clock Only*.

### Character & interaction
- **Natural roaming & calm idle:** Miku autonomously walks 2–3 waypoint routes across the round watch face (2.5–5 seconds per walk) and rests in a calm breathing, gently swaying idle pose with occasional look-around glances.
- **Contextual greeting wave:** Miku waves specifically when the watch screen wakes up / you raise your wrist, or when you lightly tap her while she is idle or walking.
- **Gestures:** tap to greet or poke, double-tap for hearts, drag to carry, flick to throw.
- **Head Pat:** rub your finger back and forth on top of Miku's head; she squints, releases pink hearts and gains friendship XP.
- **Friendship levels:** interactions earn XP and raise Miku's friendship level.
- **Opacity:** 100 %, 75 % or 50 %, handy when Miku walks over your phone apps.
- **Speech bubbles** (optional, off by default).
- **Tilt & Shake physics** via the accelerometer (optional, off by default).
- **Notification Jump:** Miku reacts when a notification arrives.
- **Haptics:** subtle vibration feedback.

### Leek toy
- Spawn a leek by **double-tapping the floating clock**, **pressing and holding Miku**, or using **Throw Leek** in Quick Actions.
- Drag, carry, tease and fling the leek; Miku chases it and reacts.

### Mini games & fun (v0.7.0)
Open **Games** in Quick Actions and pick one. Games run on the watch face or the phone screen, keep your best score, earn friendship XP and cost nothing while you don't play.

| Game | How it works |
| --- | --- |
| **Leek Rain** | 30 seconds of falling leeks. Carry Miku to catch them: green 1 point, golden 3 |
| **Hide and Seek** | Miku hides behind the edge of the screen and peeks out head first. Tap her; faster finds score more. 5 rounds |
| **Hoop Throw** | Fling Miku through the hoop for 45 seconds. Every hit in a row is worth one point more |
| **Tap to the Beat** | Put on a song and tap Miku four times to its beat. Then tap whenever the ring closes around her and build a combo |

- **Tricks:** now and then Miku does a somersault, a pirouette or a moonwalk, or on request with **Do a Trick** (can be switched off).
- **Fortune:** Miku draws a little fortune for you.
- **Special Days:** fireworks and a party hat on 31 December, 1 January, Miku Day (9 March, "mi-ku") and her birthday (31 August). Can be switched off.

### Size (v0.7.0)
**Size** in the settings has a slider with a true-to-scale preview, − and + buttons and the fixed sizes. On phones it goes up to 120% of the screen width (Miku then nearly fills the screen) and a fresh install starts at 50%; on watches it goes up to 80% and still starts at Medium. A size you picked in an earlier version stays as it is.

A big Miku only takes touches on her body, steps back while the MikuWatch settings are open, and shrinks for the mini games. Sharp 1024 px drawings are loaded only when she is big; `miku-watch-overlay/art/hd/upscale.py` makes them.

### Cosmetics (v0.7.0)
Open **Cosmetics** in the settings and dress Miku up: 42 accessories in five slots, freely combined, with a live preview.

- **Hair clip**: sakura flower, sakura branch, rose, sunflower, bow, star, heart, butterfly, snowflake, strawberry, music note
- **Hat & Ears**: cat ears, bunny ears, crown, flower crown, halo, headphones, beanie, beret, mini top hat, party hat, New Year hat, reindeer antlers, witch hat
- **Face**: round, sun, heart and star glasses, cheek hearts, cat whiskers, bandage
- **Neck**: scarf, bow tie, bell collar, medal, flower garland
- **Back**: angel, butterfly, fairy and bat wings, cape, balloons

Most of them come in 11 colors. **Surprise outfit** picks a random combination and **Back to default** takes everything off. Nothing is worn until you pick something: the level-based crown, headphones and particles stay exactly as they were, and a hat you pick simply takes the place of the crown or headphones.

The accessories are original drawings made by `miku-watch-overlay/art/cosmetics/art.py`; `CosmeticAnchors.kt` holds their place on every pose, and `preview.py` draws them all for a check by eye.

### Concert & effects
- **Concert & Glowstick mode:** start a 12-second mini concert with light sticks and stage lights from Quick Actions or by shaking your wrist twice quickly. The effect layer covers the **entire round display** and is fully **touch-transparent**.
- **Effects & Accessories:** Auto (by Level), Sakura Petals, Star Halo, Snowflakes, Mini Crown, Headphones, or Off. Particles float across the whole screen without blocking touches.

### Floating clock
- A draggable clock overlay with **6 designs**: Cyber Pill, Neon Glow, Miku 01, Retro LCD, Minimal and Kawaii Bubble.
- **5 fonts:** CaYa Font, Modern Bold, Cyber Mono, Classic Serif and Pixel.
- **5 accent colors:** Miku Teal, Sakura Pink, Cyber Gold, Neon Violet and Pure Ice.
- Adjustable clock size, plus **Steal Clock** — Miku grabs the clock and runs off with it.

### Visibility
- **Strict Watch-Face-Only mode:** Miku and the clock appear only on the watch face and hide in menus and other apps.
- Other modes: *Watch face + watch menus* and *Show Miku everywhere* (on other screens only Miku stays; the clock hides automatically).

### Daily companion
- **Step Counter Buddy:** Miku jumps and congratulates you at daily step milestones (1,000 / 2,500 / 5,000 / 7,500 / 10,000, then every +5,000).
- **Hourly Mini Show:** at every full hour (`:00`) Miku hops next to the floating clock and waves. Can be toggled.
- **`:39` celebration** at every `xx:39`.
- **Sleepy Night Poke:** at night (23:00–05:00), poking sleeping Miku makes her yawn, mumble "5 more minutes..." and fall back asleep.
- **Focus / Pomodoro Buddy:** Miku sits quietly in the corner with a small countdown of 15, 25, 45 or 60 minutes; when time is up she jumps and vibrates to announce the break, also while the screen is off. (In deep sleep the system may delay it by a few minutes.)

### Battery
- **Animation** setting: *Smooth*, *Balanced* or *Battery saver*. The system's own battery saver switches to *Battery saver* automatically.
- Miku draws fewer frames while she rests, sleeps or keeps you company during a focus session, and the overlay stays idle while another app hides her.

### Companion watch faces
- [`miku-aod-watchface`](miku-aod-watchface/) is a Watch Face Format watch face with a sleeping Miku in always-on display.
- Options: 5 color themes, 3 backgrounds (Cyber Miku Ring, Starry Night, Pure Minimal Black), AOD Miku style (Shimeji, Classic or Clock Only), seconds arc and two bottom complications.
- [`caya-watchface`](caya-watchface/) is the **"CaYa"** Watch Face Format watch face shown in the demo GIFs and the *Custom watch face with Miku* screenshot.
- Both are separate, code-free WFF packages, so they appear in the watch's **Add watch face** list after installation and can be used together with the Miku overlay.

### Android phones (v0.6.0)
- **One universal APK** for Wear OS smartwatches and Android phones. The watch hardware feature is optional, so the same `miku-watch` APK installs on phones, while Wear OS still sees it as a standalone watch app.
- On phones Miku uses the full rectangular screen: she walks, gets dragged and flung, and bounces off all four edges, and the leek, floating clock and speech bubbles stay inside the safe area below the status bar and above the navigation bar / gesture pill.
- Miku and the floating clock are sized in dp for phone screens, and full-screen effects (concert, sakura, snow, stars) cover the whole phone screen.
- Rotating the phone updates the screen size automatically.
- The home screen is detected from the phone's default launcher (plus common launchers such as Samsung One UI Home, Pixel Launcher, MIUI / HyperOS and Nova).
- Visibility on phones defaults to **Show Miku everywhere** (she walks over your apps too); you can switch to **Home screen only** in Settings. On watches the default stays **Watch face only**.
- The Settings screen adapts to tall phone screens with a centered, comfortably padded layout.
- Round Wear OS watch behavior is unchanged.

### Localization
- Fully localized in **English** and **Turkish**.

---

## Repository layout

```
MikuWatch/
├── miku-watch-overlay/     # Main non-root interactive Shimeji overlay app (accessibility service + settings)
├── miku-aod-watchface/     # Companion customizable AOD watch face (Watch Face Format)
├── caya-watchface/         # Companion "CaYa" watch face shown in the demo GIFs (Watch Face Format)
├── docs/media/             # Screenshots and demo GIFs
├── .github/                # Sponsor button and automatic build / emulator checks
├── LICENSE
└── README.md
```

## Requirements

| Component | Requires |
| --- | --- |
| `miku-watch-overlay` | Wear OS 3+ (Android 11 / API 30+), tested on Galaxy Watch 7; Android phones with Android 11 / API 30+ (universal APK since v0.6.0) |
| `miku-aod-watchface` | Wear OS 4+ (API 33+, Watch Face Format) |
| `caya-watchface` | Wear OS 4+ (API 33+, Watch Face Format) |
| Installation | A computer with `adb`, and Wireless debugging enabled on the watch |

---

## Installation

### 1. Download the APKs

Download the latest APKs from the [**Releases**](../../releases/latest) page:

- `miku-watch-v0.7.0.apk` — the main non-root interactive Shimeji overlay app (`miku-watch-overlay`)
- `miku-aod-watchface-v2.0.2.apk` — the optional companion customizable AOD watch face (`miku-aod-watchface`)
- `caya-watchface-v1.0.0.apk` — the optional companion "CaYa" watch face shown in the demo GIFs (`caya-watchface`)

On your watch, open **Settings → Developer options → Wireless debugging** and pair/connect:

```bash
adb connect <WATCH_IP>:<PORT>
```

### 2. Install

```bash
adb install -r miku-watch-v0.7.0.apk
adb install -r miku-aod-watchface-v2.0.2.apk   # optional
adb install -r caya-watchface-v1.0.0.apk        # optional
```

To use a companion watch face, long-press the current watch face, tap **Add watch face**, and pick **Miku AOD Watch Face** or **CaYa** from the list.

### 3. Enable the overlay

Open **Miku Watch** from the watch's app list, tap **Open Accessibility Settings**, and turn on **Miku Watch Overlay** under *Installed apps / Downloaded services*.

**On an Android phone:** install the same main APK (`adb install -r miku-watch-v0.7.0.apk`, or open it on the phone), open **Miku Watch**, tap **Open Accessibility Settings**, and turn on **Miku Watch Overlay** under *Installed apps / Downloaded apps*. The companion watch faces are Wear OS only and are not needed on phones.

Alternatively, enable it from the computer:

```bash
adb shell settings put secure enabled_accessibility_services com.cayadev.mikuwatch/com.cayadev.mikuwatch.MikuAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

> If you already use another accessibility service, append the Miku service to the existing value with a colon (`:`) instead of replacing it.

#### Optional permissions

**Phone music detection** (so Miku dances to music playing on your phone) needs notification listener access. Grant it with:

```bash
adb shell cmd notification allow_listener com.cayadev.mikuwatch/com.cayadev.mikuwatch.MikuNotificationListenerService
```

**Step Counter Buddy** needs physical activity recognition:

```bash
adb shell pm grant com.cayadev.mikuwatch android.permission.ACTIVITY_RECOGNITION
```

---

## Building from source

Requires JDK 17 and the Android SDK (API 34). Each module is a standalone Gradle project; create a `local.properties` with your SDK path if `ANDROID_HOME` is not set:

```bash
git clone https://github.com/CaYatur/MikuWatch.git
cd MikuWatch

# Main overlay app
cd miku-watch-overlay
./gradlew :app:assembleDebug
# -> app/build/outputs/apk/debug/app-debug.apk

# Companion AOD watch face
cd ../miku-aod-watchface
./gradlew :app:assembleRelease
# -> app/build/outputs/apk/release/app-release.apk

# Companion "CaYa" watch face (reuses the AOD module's Gradle wrapper)
cd ../caya-watchface
../miku-aod-watchface/gradlew :app:assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

Run the unit tests of the overlay app with `./gradlew :app:testDebugUnitTest`. Every push that touches the overlay is also built on GitHub Actions, where the APK is installed on a phone and a Wear OS emulator to check the on/off switch, including after a reboot.

The **Draft release** workflow (Actions page, *Run workflow*) builds the APK signed with the key from the repository secrets `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`, checks that it matches the last release and prepares a draft with the notes from `.github/release-notes/`.

> An update installs over the existing app only if both APKs are signed with the same key. Releases all use one key. The test APK that every push builds has a throw-away debug key, so uninstall the app before trying that one.

> Watch Face Format watch faces must be built as **release** builds (`assembleRelease`). Debug builds are marked debuggable and embed an empty `classes.dex`, which makes Wear OS hide them from the **Add watch face** list.

On Windows use `gradlew.bat` instead of `./gradlew`. Without a signing key, `assembleRelease` of the overlay app gives an unsigned APK (use `assembleDebug` for your own device); the watch faces are signed with the local debug key.

---

## Disclaimer

MikuWatch is an **unofficial, free, non-commercial open-source fan project**. It is not affiliated with, endorsed by, or sponsored by Crypton Future Media, INC.

**Hatsune Miku** is a character and trademark of **Crypton Future Media, INC.** The character artwork is shared here in the spirit of the [Piapro Character License](https://piapro.net/intl/en_for_creators.html), which permits non-commercial fan use. Please do not use this project or its assets commercially.

## License

The source code is released under the [MIT License](LICENSE) © 2026 Çağan Turgut (CaYaDev).

Third-party assets keep their own licenses: *Pixelify Sans* is licensed under the [SIL Open Font License 1.1](https://scripts.sil.org/OFL). Character artwork remains subject to the terms described above.
