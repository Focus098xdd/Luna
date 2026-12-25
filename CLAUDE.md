# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Luna is an iPadOS-style Android launcher (home screen, launchpad, control center, Dynamic Island, AssistiveTouch, widgets) whose repository also contains Luna Auto, the phone side of Android Auto (currently not in the app).

## Commands

Needs JDK 17+ and the Android SDK (`local.properties` → `sdk.dir`). minSdk is 26.

```sh
./gradlew assembleDebug      # APK in mainapp/build/outputs/apk/debug
./gradlew installDebug       # build and install on a connected device
./gradlew :mainapp:testDebugUnitTest :module:auto:testDebugUnitTest :module:aap:test :module:apple:testDebugUnitTest :module:link:testDebugUnitTest :module:board:testDebugUnitTest   # all tests (JVM only)
./gradlew :mainapp:testDebugUnitTest --tests '*WifiShellTest'                          # one test class
./gradlew :module:aap:test --tests '*FrameIoTest'                                      # aap is pure JVM: "test", no variant
./gradlew :mainapp:lintDebug
```

- Never run two Gradle builds in this folder at once (another agent session counts). They overwrite each other's `build/` and fail with false errors such as "package … does not exist", `NoClassDefFoundError` in tests, or a missing `merged.dir`. Check `ps` for a running `gradle-wrapper.jar` first.
- `module/apple` has native code: it needs NDK 27.0.12077973, CMake 3.22.1, Python 3 and Perl, and its first build downloads and compiles OpenSSL, which takes minutes. It builds for ARM only.
- `module/aap` can be tried without a car: `:module:aap:runPhoneSim` and `:module:aap:runHeadUnit` (see its `build.gradle.kts`).

## Architecture

**Two generations of code live side by side.** The working launcher is plain Java with Views in `mainapp` (`io.github.focus098xdd.luna`, no Compose). `module/*` is Kotlin (`com.example.luna.*`) behind the `LunaModuleApi` contract in `module/common`.

- `LunaModules` (mainapp) creates every module and starts them from `MainActivity`; Luna Settings lists each one's `status()`. A new module needs: `settings.gradle`, `mainapp/build.gradle`, `LunaModules`.
- `module/controlcenter` and `dynamicisland` are mostly frames with placeholders. **The real control center and Dynamic Island are in `mainapp`** (`controlcenter/`, `overlay/DynamicIsland`); change those, not the modules of the same name. `LunaEvent` is declared but nothing publishes it.
- `module/auto` (Compose, package `net.prototux.aare`) and `module/aap` (the Android Auto Projection protocol, *not* Apple) are imported from AARE / F-Auto. Keep the upstream package names so upstream changes still cherry-pick. They are GPL-3.0-or-later, so the whole app is distributed under the GPL.
- `module/board` is real: the LunaBoard keyboard, imported Java that keeps its upstream package `io.github.focus098xdd.lunaboard` (don't rename `LunaBoardService`: Android stores it). Its settings are in `SettingsActivity.buildBoard`. See `module/board/README.md`.
- `module/link` is real: `LunaLink` (Android: key store, mDNS, settings state) around `LinkNode` (plain Kotlin: one mutual-TLS connection per request, trust by public key id). Linking takes a one-time code, scanned (`ScanActivity`) or typed. Requests: status, files (`SharedFiles`: look, copy, add; never replace or delete) and the screen (`ScreenShare`: MediaProjection as JPEGs, touches back through `RemoteTouch` in `AssistiveTouchService`). Files and screen are off until switched on, on the device that shares them, and Android asks before every screen session: keep it that way. Without a shared network `LinkBluetooth` carries the same TLS (`EngineTls`) over a BLE channel, but never the screen. `LinkNodeTest` runs two devices on the JVM. Its app is `link/` in mainapp (`LinkActivity`, `FilesActivity`, `RemoteActivity`), in the home process.
- `module/apple` is real, not a frame: `AirPods` (battery, ear detection, noise control; the launcher's widget, island and Bluetooth list read it) and `AirPlayService`/`AirPlayActivity` (screen mirroring and audio receiver, off by default). `src/main/cpp` and `io.github.jqssun.airplay` are imported; the JNI names depend on that package name. See `module/apple/README.md`.
- **Luna Auto (`module/auto`, `module/aap`) is disabled until its rework**: still in `settings.gradle`, so it builds and its tests run, but `mainapp` doesn't depend on it. `module/auto/README.md` says how to turn it on again.

**Launcher wiring.** `MainActivity` builds the controllers (`home/`, `launchpad/`, `controlcenter/`, `wallpaper/`, `widgets/`) and connects them. `SettingsActivity` is a separate task: it writes preferences and calls `markChanged()`, and `MainActivity` rebuilds itself when it returns and sees a new stamp.

**Over other apps.** `AssistiveTouchService` (accessibility service) owns the overlay windows: the floating button, `DynamicIsland`, `StandbyMode`, and the control center when opened over an app. `AssistiveTouchService.sync()` applies changed preferences. `MediaListenerService` (notification listener) is what grants access to media sessions and passes notifications on.

**Privileged actions** go through `system/RootShell`, which uses `su` and falls back to Shizuku (`ShizukuShell` → `ShizukuCommandService`, loaded by class name, so keep its rule in `src/main/keepRules`). Every feature must still degrade without either.

**Layout.** Screens are drawn on a Figma canvas and scaled by `ui/DesignScale`: 1200×720 for tablets (landscape), 440×980 for phones (portrait). XML values are canvas pixels written as dp. Most screens have a `_phone.xml` twin, so change both. Light/dark is Luna's own setting (`ui/LunaTheme`), not the system's. `glass/LiquidGlass` needs Android 13 and has a flat fallback.

**LunaMaps** (`maps/`) is a second launcher icon in the same APK, running in its own process (`:maps`). MapLibre draws OpenFreeMap tiles with `assets/maps/style.json`, whose `@names` `MapStyle` replaces with light or dark colours; `MapsApi` asks Photon (search) and OSRM (routes). No Google services and no keys.

**LunaCalendar** (`calendar/`) is a third one, in the home process, over Android's own events (`CalendarContract`).

**Dialogs** are always `ui/IosDialog` (with `ui/WheelView` for times), never Android's `AlertDialog` or pickers. `ui/AppWindow` sets up the window of the small apps.

**Home grid.** Slot = page × 24 + row × 6 + column (`home/HomeLayoutStore`); widgets cover a rectangle of slots. Hidden apps (Luna Settings → Hide Apps) are left out by `LauncherAppRepository.getLaunchableApps`. A folder (`home/HomeFolder`) is a `LauncherApp` with the key `folder:<id>`, made by dropping one app on another; it can't be in the Dock.

## Things to know

- The app's version is the build's date and time (`mainapp/build.gradle`); the version code counts minutes.
- Logic worth testing is kept as plain Java/Kotlin without Android types (e.g. `WifiShell`, `WeatherCondition`); unit tests run with `returnDefaultValues = true`.
- Raise `autoVersionCode` in `module/auto/build.gradle` when a Shizuku service there changes, or Shizuku keeps running the old one.
- When adding files that hold keys, pairing codes or car data, exclude them in both `res/xml/backup_rules.xml` and `data_extraction_rules.xml`.
- More docs: `module/auto/README.md` (origin, license, changes), `VEHICLE_FEED.md` (protocol), `CUSTOM_MODELS.md`.
