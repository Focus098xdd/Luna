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
    <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+" />
  </p>

</div>

## ✨ Features

| Feature | Status | What it does |
|---|---|---|
| **Home Screen** | 🟢 Works | 6 × 4 pages of apps with their names, swipe between pages, long-press to move, remove or uninstall, drag icons between pages and into the dock |
| **Dock** | 🟢 Works | Up to 7 apps plus the launchpad button, reorder by dragging |
| **LaunchPad** | 🟢 Works | Every app, with names and search, over a blurred wallpaper; drag apps onto the home screen |
| **Hide apps** | 🟢 Works | Luna Settings → Hide Apps: takes apps off the home screen, the Dock and LaunchPad without uninstalling them |
| **Updates** | 🟢 Works | Finds new versions in this repository's releases, downloads them on Wi-Fi and asks before installing. Switch it off in Luna Settings → About |
| **LunaMaps** | 🟢 Works | A map app of its own: search, places, favorites, 3D buildings, and driving, walking and cycling directions from OpenStreetMap data, with spoken turn-by-turn navigation (Google text-to-speech or any other engine). It is also the map of Luna Auto, and an Android Auto app; Google's Android Auto shows it in a real car only if it was installed from a store such as Google Play |
| **LunaCalendar** | 🟢 Works | A calendar app of its own for the events already on the device: month view, day list, and adding, editing and deleting events |
| **LunaLight** | 🟢 Works | A Lightroom-style photo editor of its own: Auto Enhance, light, curve, color, effects and detail sliders, presets, crop and straighten, undo, and masks. Say what to change, such as "make the sky more dramatic" or "car darker, everything else gray", and it moves the sliders, of the photo or of the part you named (English, light and color only). Auto Enhance measures the photo and sets the sliders, in one of six styles; the small AI model for it is in the app. Nothing is uploaded, and every slider stays yours to change. Select an object by tapping it or by describing it ("red car") with Meta's SAM 3, which runs on the device after a one-time download (330 to 730 MB) and needs a 64-bit device with about 1.6 GB of free memory. Upscale makes a copy with two or four times the width and height and sharper detail, on the device: photos up to about 12 megapixels, results up to about 50. A large photo takes minutes, and the added detail is a guess, so small faces and text can come out wrong. The originals are never changed |
| **LunaCamera** | 🟢 Works | A camera app of its own with film-camera controls, for photos and videos: shutter angle or speed, ISO, white balance and tint, focus and zoom, each automatic or by hand. The volume buttons zoom, and with LunaKeyService the power button is the shutter (Android 15 or newer, root or Shizuku). The viewfinder has zebra, focus assist, false color, frame guides, grid, level, safe area, histogram, sound levels and LUTs (five looks, or your own `.cube` files), which you can only look through or save into the picture. Videos in H.264 or HEVC up to 4K and 60 frames per second, photos as JPEG and DNG in 4:3, 16:9 or 1:1, also while filming. What it offers depends on what the device's camera allows |
| **LunaConnect** | 🟢 Works | Links your phone and tablet: see each other's battery and network, copy files both ways, and see and control each other's screen. Encrypted, and files and screen are off until you share them. Without shared Wi-Fi it falls back to Bluetooth (no remote control there) |
| **Folders** | 🟢 Works | Drop an app onto another on the home screen; hold a folder to rename it |
| **Wallpaper** | 🟢 Works | Luna's own wallpaper, independent of the system one, with recent wallpapers to switch back to |
| **Status widget** | 🟢 Works | Clock plus a battery ring with Wi-Fi in the middle; the ring turns green while charging |
| **Control Center** | 🟢 Works (root or Shizuku) | Wi-Fi, Bluetooth, now playing, brightness and volume; swipe down on the right of the home screen or tap the status area |
| **Notification Center** | 🟢 Works | Your notifications next to the Control Center: tap to open, swipe to dismiss, Clear All |
| **Dynamic Island** | 🟢 Works | A pill at the top of every app for now playing, charging, new notifications and incoming calls, which you can answer or decline there. On a phone held sideways it only shows calls, at the top left |
| **AssistiveTouch** | 🟢 Works | A floating button over every app with Home, Back, Recents, Control Center, Notifications, screenshot, lock and volume |
| **LunaKeyService** | 🟢 Works | Gives the power button, the volume buttons and any other button something else to do when pressed, pressed two or three times, or held: open an app, flashlight, screenshot, play or pause and more. The power button needs root or Shizuku; without them only pressing it twice works. Android's own power button actions still happen too, except in LunaCamera |
| **Liquid Glass** | 🟢 Works (Android 13+) | Clear, refractive glass for the dock, Control Center, menus and search; can be turned off |
| **Light & Dark themes** | 🟢 Works | Chosen in Luna Settings, independent of the system theme |
| **Luna Settings** | 🟢 Works | An iPad-style settings app for all of the above |
| **Luna Auto** | ✅ Works in its preview; not tried in a real car yet | The phone side of Android Auto with Luna's own car screen: live 3D car, LunaMaps with directions, LunaCast (your phone's screen in the car) and a test drive page. See [`module/auto`](module/auto/README.md) |
| **AirPods** | 🟡 Not yet tried with real AirPods | Battery of each pod and the case, pause when you take one out, noise control from the Bluetooth list |
| **AirPlay** | 🟡 Not yet tried with a real iPhone | Shows an iPhone, iPad or Mac screen on your device and plays its sound; turn it on in Luna Settings → Apple Devices |
| **Widgets** | 🟢 Works | Apple-style Clock, Batteries, Calendar, Weather (Open-Meteo, by city), Music and Photos widgets in Small / Medium / Large; add them from the gallery, hold to move or remove. Other apps can add their own: [make a widget](module/widget/README.md) |

## 📋 Requirements

- An Android device running **Android 8.0** or later (tablets use landscape; phones use portrait)
- **Android 13+** for Liquid Glass (older versions keep a flat translucent look)
- **Root** (Magisk or similar) or **Shizuku** for privileged Control Center actions and for the power button in LunaKeyService. Without either, Luna uses Android's system settings for Wi-Fi and Bluetooth changes.
- Optional permissions, each asked for only when you use the feature:
  - **Notification access**: Notification Center, Dynamic Island and the now-playing card
  - **Accessibility service**: AssistiveTouch, the Dynamic Island and LunaKeyService
  - **Change secure settings**: only for LunaCamera's shutter on the power button. Luna gives it to itself through root or Shizuku, to be able to give the button back to Android at any time
  - **Modify system settings**: the brightness slider

## 🚀 Getting started

1. Download or build the APK and install it.
2. Press Home and choose **Luna** as your default home app (or use Luna Settings → Default Home App).
3. Open **Luna Settings** to pick a theme and wallpaper and to turn on the Dynamic Island and AssistiveTouch.

### Shizuku access

Install and start [Shizuku](https://shizuku.rikka.app/) first. On a non-rooted device, Shizuku must be started through Wireless debugging after each reboot. Return to Luna and tap the status area to open Control Center, then approve Luna's Shizuku permission request. A Shizuku session runs commands with Shizuku's shell or root identity, depending on how Shizuku was started.

## 🛠️ Building

The launcher is plain Java; Luna Auto and the other modules are Kotlin. You need JDK 17 or later and the Android SDK.

```sh
git clone https://github.com/Focus098xdd/Luna.git
cd Luna
./gradlew assembleDebug    # build the APK (mainapp/build/outputs/apk/debug)
./gradlew installDebug     # build and install on a connected device
```

On Windows, use `gradlew.bat` instead of `./gradlew`.

### Folders

| Folder | What it is |
|---|---|
| `mainapp/` | The launcher, and the app you install |
| `module/auto`, `module/aap` | Luna Auto, and the Android Auto protocol it speaks. |
| `module/apple` | AirPods and the AirPlay receiver (see its [README](module/apple/README.md)) |
| `module/link` | LunaConnect: links Luna devices with a QR or typed code; status, files and remote control over Wi-Fi, with Bluetooth as the fallback |
| `module/board` | LunaBoard: the iPad-style keyboard, from [Focus098xdd/LunaBoard](https://github.com/Focus098xdd/LunaBoard) (Luna Settings → LunaBoard) |
| `module/key` | LunaKeyService: tells which button was pressed and how, and what it should do (Luna Settings → LunaKeyService) |
| `module/controlcenter`, `dynamicisland` | Frames for later: they start and report their state in Luna Settings → Luna Modules, but do little yet |
| `module/widget`, `widget-sample` | The library for making your own Luna widgets, with its [guide](module/widget/README.md), and an example to copy |
| `module/common` | What the modules share |

## 🙏 Credits

- [Inter](https://rsms.me/inter/) by Rasmus Andersson, under the SIL Open Font License (see [`licenses/Inter-OFL.txt`](licenses/Inter-OFL.txt))
- LunaLight's Auto Enhance: the styles and scene recognition are from [AdaptivePhotoNet-6M](https://github.com/phiiggfdg/adaptive-retouch-6m-onnx) by Trần Phi under the [Apache License 2.0](mainapp/src/main/assets/light/PHOTONET_LICENSE.txt), also on [Hugging Face](https://huggingface.co/Phitran21/AdaptivePhotoNet-6M-ONNX). The app has a repaired copy, made by [photonet_graph.py](tools/photonet_graph.py)
- LunaLight's Upscale: the model `realesr-general-x4v3` from [Real-ESRGAN](https://github.com/xinntao/Real-ESRGAN) by Xintao Wang under the [BSD 3-Clause License](mainapp/src/main/assets/light/REALESRGAN_LICENSE.txt). The app has its weights as half floats, made by [upscale_weights.py](tools/upscale_weights.py), and runs them with its own shaders
- LunaLight's object selection: [SAM 3](https://github.com/facebookresearch/sam3) by Meta under the [SAM License](mainapp/src/main/assets/light/SAM_LICENSE.txt), run by [ONNX Runtime](https://onnxruntime.ai) (MIT). The app has only a changed copy of the image encoder's graph; the weights are downloaded from [parodiniccolo](https://huggingface.co/parodiniccolo/sam3-dual-webgpu), [onnx-community](https://huggingface.co/onnx-community/sam3-tracker-ONNX), [danilobukvic](https://huggingface.co/danilobukvic/sam3-text-onnx) and [Autognosi](https://huggingface.co/Autognosi/sam3-onnx-vulkan) on Hugging Face. The word list is from OpenAI's [CLIP](https://github.com/openai/CLIP) (MIT). How it is used follows [LightCraft](https://github.com/storytold/lightcraft)
- LunaCamera's controls follow [Blackmagic Camera](https://www.blackmagicdesign.com/products/blackmagiccamera). It has no code or artwork from it and nothing to do with Blackmagic Design
- Luna Auto: [AARE](https://github.com/prototux/aare) and F-Auto, GPL-3.0-or-later, so the whole app is distributed under the GPL; its other credits are in [`module/auto/README.md`](module/auto/README.md)
- Design inspired by Apple's iPadOS
