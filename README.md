<div align="center">

  <img src="imgs/logo.png" alt="Luna logo" width="100" height="auto" />
  <h1>Luna</h1>
  <p>An iPadOS-inspired Android launcher that turns your tablet's home screen into something more beautiful, intuitive and productive.</p>

  <p>
    <a href="https://github.com/Focus098xdd/Luna/commits/main">
      <img src="https://img.shields.io/github/last-commit/Focus098xdd/Luna" alt="last commit" />
    </a>
    <a href="https://github.com/Focus098xdd/Luna/issues">
      <img src="https://img.shields.io/github/issues/Focus098xdd/Luna" alt="open issues" />
    </a>
    <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 7.0+" />
  </p>

</div>

## ✨ Features

| Feature | Status | What it does |
|---|---|---|
| **Home Screen** | 🟢 Works | 6 × 4 pages of apps with their names, swipe between pages, long-press to move, remove or uninstall, drag icons between pages and into the dock |
| **Dock** | 🟢 Works | Up to 7 apps plus the launchpad button, reorder by dragging |
| **LaunchPad** | 🟢 Works | Every app, with names and search, over a blurred wallpaper; drag apps onto the home screen |
| **Wallpaper** | 🟢 Works | Luna's own wallpaper, independent of the system one, with recent wallpapers to switch back to |
| **Status widget** | 🟢 Works | Clock plus a battery ring with Wi-Fi in the middle; the ring turns green while charging |
| **Control Center** | 🟢 Works (root or Shizuku) | Wi-Fi, Bluetooth, now playing, brightness and volume; swipe down on the right of the home screen or tap the status area |
| **Notification Center** | 🟢 Works | Your notifications next to the Control Center: tap to open, swipe to dismiss, Clear All |
| **Dynamic Island** | 🟢 Works | A pill at the top of every app for now playing, charging and new notifications |
| **AssistiveTouch** | 🟢 Works | A floating button over every app with Home, Back, Recents, Control Center, Notifications, screenshot, lock and volume |
| **Liquid Glass** | 🟢 Works (Android 13+) | Clear, refractive glass for the dock, Control Center, menus and search; can be turned off |
| **Light & Dark themes** | 🟢 Works | Chosen in Luna Settings, independent of the system theme |
| **Luna Settings** | 🟢 Works | An iPad-style settings app for all of the above |
| **Widgets** | 🟢 Works | Apple-style Clock, Batteries, Calendar, Weather (Open-Meteo, by city), Music and Photos widgets in Small / Medium / Large; add them from the gallery, hold to move or remove |

## 📋 Requirements

- An Android device running **Android 7.0** or later (tablets use landscape; phones use portrait)
- **Android 13+** for Liquid Glass (older versions keep a flat translucent look)
- **Root** (Magisk or similar) or **Shizuku** for privileged Control Center actions. Without either, Luna uses Android's system settings for Wi-Fi and Bluetooth changes.
- Optional permissions, each asked for only when you use the feature:
  - **Notification access**: Notification Center, Dynamic Island and the now-playing card
  - **Accessibility service**: AssistiveTouch and the Dynamic Island
  - **Modify system settings**: the brightness slider

## 🚀 Getting started

1. Download or build the APK and install it.
2. Press Home and choose **Luna** as your default home app (or use Luna Settings → Default Home App).
3. Open **Luna Settings** to pick a theme and wallpaper and to turn on the Dynamic Island and AssistiveTouch.

### Shizuku access

Install and start [Shizuku](https://shizuku.rikka.app/) first. On a non-rooted device, Shizuku must be started through Wireless debugging after each reboot. Return to Luna and tap the status area to open Control Center, then approve Luna's Shizuku permission request. A Shizuku session runs commands with Shizuku's shell or root identity, depending on how Shizuku was started.

## 🛠️ Building

Luna is written in plain Java (no Kotlin, no Compose). You need JDK 17 or later and the Android SDK.

```sh
git clone https://github.com/Focus098xdd/Luna.git
cd Luna
./gradlew assembleDebug    # build the APK (app/build/outputs/apk/debug)
./gradlew installDebug     # build and install on a connected device
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

## 🙏 Credits

- [Inter](https://rsms.me/inter/) by Rasmus Andersson, under the SIL Open Font License (see [`licenses/Inter-OFL.txt`](licenses/Inter-OFL.txt))
- Design inspired by Apple's iPadOS
