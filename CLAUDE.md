# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Luna is an iPadOS-style Android launcher (home screen, launchpad, control center, Dynamic Island, AssistiveTouch, widgets) whose repository also contains Luna Auto, the phone side of Android Auto.

## Commands

Needs JDK 17+ and the Android SDK (`local.properties` → `sdk.dir`). minSdk is 26.

```sh
./gradlew assembleDebug      # APK in mainapp/build/outputs/apk/debug
./gradlew installDebug       # build and install on a connected device
./gradlew assembleRelease    # the APK to hand out: same key as debug, but not debuggable (about 30 MB less memory, a third less CPU)
./gradlew :mainapp:testDebugUnitTest :module:auto:testDebugUnitTest :module:aap:test :module:apple:testDebugUnitTest :module:link:testDebugUnitTest :module:board:testDebugUnitTest :module:key:testDebugUnitTest   # all tests (JVM only)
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
- `module/key` is real: `LunaKeyService`, what the device's buttons do. It is no Android service: it runs inside `AssistiveTouchService` (Luna has one accessibility entry, keep it that way), which hands it the keys and carries out the actions (`keys/KeyAction` in mainapp, saved by name). `Presses` (plain Kotlin, tested) tells presses and holding apart. Android gives an accessibility service every button but power; that one is read with `getevent` through `RootShell.stream` (`RawKeys`) and can't be blocked, and without a shell only a double press is seen, from the screen going off and on. Volume presses with nothing bound are made up for by changing the volume. It steps aside while LunaCamera is in front, which uses the volume buttons. `input keyevent` and `adb emu event` don't reach the key filter: test with a virtual device from `adb shell uinput -`. Force-stopping Luna (also `am start -S`) switches its accessibility service off.
- `module/link` is real: `LunaLink` (Android: key store, mDNS, settings state) around `LinkNode` (plain Kotlin: one mutual-TLS connection per request, trust by public key id). Linking takes a one-time code, scanned (`ScanActivity`) or typed. Requests: status, files (`SharedFiles`: look, copy, add; never replace or delete) and the screen (`ScreenShare`: MediaProjection as JPEGs, touches back through `RemoteTouch` in `AssistiveTouchService`). Files and screen are off until switched on, on the device that shares them, and Android asks before every screen session: keep it that way. Without a shared network `LinkBluetooth` carries the same TLS (`EngineTls`) over a BLE channel, but never the screen. `LinkNodeTest` runs two devices on the JVM. Its app is `link/` in mainapp (`LinkActivity`, `FilesActivity`, `RemoteActivity`), in the home process.
- `module/apple` is real, not a frame: `AirPods` (battery, ear detection, noise control; the launcher's widget, island and Bluetooth list read it) and `AirPlayService`/`AirPlayActivity` (screen mirroring and audio receiver, off by default). `src/main/cpp` and `io.github.jqssun.airplay` are imported; the JNI names depend on that package name. See `module/apple/README.md`.
- Luna Auto (`module/auto`, `module/aap`) is in the app: its `AareApp` is the application class (in every process), and it brings the `ShizukuProvider` for all of Luna. It has its own notification listener and accessibility service beside Luna's, in the same package, so check access by component, never by package.

- `module/widget` is the library other apps use to make widgets for Luna: plain Java, no dependencies, its own public API and package (`io.github.focus098xdd.luna.widget`), so don't rename or remove what is public there. `LunaWidget` is a ContentProvider that draws in its own app; Luna's `CustomWidgetView` shows the picture and sends taps. Never load another app's code or views into Luna: Luna holds accessibility and Shizuku rights. `module/widget-sample` is the example app the guide (`module/widget/README.md`) starts from; it isn't part of Luna's APK.

**Launcher wiring.** `MainActivity` builds the controllers (`home/`, `launchpad/`, `controlcenter/`, `wallpaper/`, `widgets/`) and connects them. `SettingsActivity` is a separate task: it writes preferences and calls `markChanged()`, and `MainActivity` rebuilds itself when it returns and sees a new stamp.

**Over other apps.** `AssistiveTouchService` (accessibility service) hosts LunaKeyService and owns the overlay windows: the floating button, `DynamicIsland`, `StandbyMode`, and the control center when opened over an app. `AssistiveTouchService.sync()` applies changed preferences. `MediaListenerService` (notification listener) is what grants access to media sessions and passes notifications on.

**Privileged actions** go through `system/RootShell`, which uses `su` and falls back to Shizuku (`ShizukuShell` → `ShizukuCommandService`, loaded by class name, so keep its rule in `src/main/keepRules`, and raise the version in `ShizukuShell.SERVICE_ARGS` when it changes). Every feature must still degrade without either.

**Layout.** Screens are drawn on a Figma canvas and scaled by `ui/DesignScale`: 1200×720 for tablets (landscape), 440×980 for phones (portrait). XML values are canvas pixels written as dp. Most screens have a `_phone.xml` twin, so change both. Light/dark is Luna's own setting (`ui/LunaTheme`), not the system's. `glass/LiquidGlass` needs Android 13 and has a flat fallback.

**LunaMaps** (`maps/`) is a second launcher icon in the same APK, running in its own process (`:maps`). MapLibre draws OpenFreeMap tiles with `assets/maps/style.json`, whose `@names` `MapStyle` replaces with light or dark colours; `MapsApi` asks Photon (search) and OSRM (routes). No keys, and no Google services except the text-to-speech engine that reads directions (`Voice`; another engine works too). `Navigator` is the one trip under way, in memory, shared by `MapsActivity`, `NavigationService` (notification) and the car; `Guidance` (plain Java) decides what is next, what to say and when the driver is off the route; `Turns` writes, draws and names each step. The `Car*` classes are LunaMaps as an Android Auto app (Car App Library, hosts allowed in `CarMapsService`): try them in F-Auto's preview; Google's Android Auto shows such apps in a real car only when they come from a store such as Play (internal testing counts).

**LunaCalendar** (`calendar/`) is a third one, in the home process, over Android's own events (`CalendarContract`).

**LunaLight** (`light/`) is a photo editor in its own process (`:light`), always dark like Lightroom. An `Edit` (slider values, `Geometry`, up to four masks) is JSON beside a photo's URI in `PhotoLibrary`; the photo is never written. `Develop` draws it on the GPU with `assets/light/develop.frag`, for the preview, the thumbnails and the saved copy; `Adjust`'s order is the shader's and the saved JSON's, so new sliders go at the end. The Auto tab changes nothing by itself. What the user types there is read by `Prompt` (plain Java word lists, no model: a word is a look in `LOOKS`, grammar, or else part of the name of a part), and parts become masks through `Sam3.describe`; it must never guess, so unknown looks are reported. Its styles are `AutoEnhance` (plain Java, slider values only): it measures and corrects the photo itself, because AdaptivePhotoNet's recipe hardly depends on the photo, and takes only the style and the scene from the model (`PhotoNet`, `assets/light/photonet.onnx`, made by `tools/photonet_graph.py` from the author's int8 file, whose own scene scores are broken). `Sam3` selects objects (tap or words) with ONNX Runtime, 64-bit only; `SamModel` downloads the pinned, checksummed weights after the user accepts Meta's license, with their Hugging Face token if they gave one (kept beside the weights, in `noBackupFilesDir`). The manifest removes ONNX Runtime's telemetry provider; keep it out. `assets/light/sam3_vision.onnx.gzip` is made by `tools/sam3_vision_graph.py` from the original graph: without its split attention the encoder needs over 3 GB. Nothing may animate while SAM 3 looks at a photo (it slowed the emulator fourfold).

**LunaCamera** (`camera/`) takes photos and films with Blackmagic-Camera-like controls, in its own process (`:camera`), always dark. `CameraEngine` drives Camera2 on its own thread; `CameraActivity` sends it a copy of `Settings` after every change (`changed()`), and only a different `Settings.setup()` rebuilds the session. The camera films straight into `MediaRecorder`'s persistent surface, without any aid in the picture; only a LUT that is to be saved goes through `Viewfinder`'s GL. Android's automatic exposure always sets shutter and ISO together, so when only one is automatic, `Exposure.meter` does it from the viewfinder's measured brightness. `WhiteBalance` turns Kelvin into gains with the sensor's own matrices. Closing the camera throws away photos under way, so `CameraEngine.close` waits for them. `Exposure`, `WhiteBalance`, `Lut` and `Framing` are plain Java, tested by `CameraTest`. To try it on an emulator, the usual virtual camera has no manual controls: `setprop vendor.qemu.sf.fake_camera both` (as root), then restart `vendor.camera-provider-2-7-google`; that one ignores white balance.

**Dialogs** are always `ui/IosDialog` (with `ui/WheelView` for times), never Android's `AlertDialog` or pickers. `ui/AppWindow` sets up the window of the small apps.

**Home grid.** Slot = page × 24 + row × 6 + column (`home/HomeLayoutStore`); widgets cover a rectangle of slots. Hidden apps (Luna Settings → Hide Apps) are left out by `LauncherAppRepository.getLaunchableApps`. A folder (`home/HomeFolder`) is a `LauncherApp` with the key `folder:<id>`, made by dropping one app on another; it can't be in the Dock.

## Things to know

- The app's version is the build's date and time (`mainapp/build.gradle`); the version code counts minutes.
- Logic worth testing is kept as plain Java/Kotlin without Android types (e.g. `WifiShell`, `WeatherCondition`); unit tests run with `returnDefaultValues = true`.
- Raise `autoVersionCode` in `module/auto/build.gradle` when a Shizuku service there changes, or Shizuku keeps running the old one.
- When adding files that hold keys, pairing codes or car data, exclude them in both `res/xml/backup_rules.xml` and `data_extraction_rules.xml`.
- More docs: `module/widget/README.md` (making widgets), `module/auto/README.md` (origin, license, changes), `VEHICLE_FEED.md` (protocol), `CUSTOM_MODELS.md`.
