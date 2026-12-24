# Luna Auto

> **Off for now (December 2026), until its rework.** The code still builds and its tests run, but it isn't in the app.
> To turn it on again: in `mainapp`, add `implementation project(':module:auto')` to `build.gradle` and `new LunaAutoModule(app)` to
> `LunaModules`, set `android:name="net.prototux.aare.AareApp"` on the manifest's `<application>`, and remove the
> `ShizukuProvider` there (this module brings its own).

The phone side of Android Auto for Luna: `module/auto` (Android) and `module/aap` (protocol, plain Kotlin).

## Origin and license

Imported from F-Auto, a fork of [AARE](https://github.com/prototux/aare), and changed for Luna in December 2026.
Both are GPL-3.0-or-later (see `LICENSE`), so an app that contains this module must be distributed under the GPL too.

## Changed for Luna

- `LunaAutoModule` connects it to the Luna app; it is a library now, not an app.
- `ui/car/LunaShell.kt`: Luna's car screen design, the default layout, in the style of the
  "Tesla Dashboard UI Component Library" Figma community file (drawn in code, no assets copied). The older layouts are still in Settings.
- The car's picture can come from a 3D model (`.glb`): Google Filament (Apache-2.0) draws it on the phone (`car/CarModel3d.kt`):
  as pictures for the drive, and live while parked, to turn and zoom (`ui/car/LiveCar.kt`).
- `car/CarLibrary.kt`: several cars, from 3D models or photos, or Luna's own car.
- `car/ModelImport.kt`: reads simple `.obj` (with `.mtl`) and binary `.fbx` models, without textures. `car/CarDoors.kt`: the user
  taps a model's doors, trunk, hood and lamps, or names them in the file; on the car screen they open and light up when the car, or
  the vehicle feed, says so. **How to make a model: `CUSTOM_MODELS.md`.**
- `assets/luna_car.glb`: Luna's own car in 3D, in five colours; the car screen shows it live unless you choose another. Made from
  "Car Concept" by Eric Chadwick, © 2024 Darmstadt Graphics Group GmbH, CC BY 4.0: credit and changes in `CAR_MODEL_LICENSE.txt`.
- The parked car can fill the whole screen (`ui/car/LunaCarView.kt`): what is open is written at its hood, trunk and doors.
- `ui/car/OfflineMapView.kt`: the map, drawn by mapsforge from OpenStreetMap, live or from downloaded files (below). It replaced a
  Google map; nothing here uses Google Play services.
- LunaCast (`mirror/`): shows the phone's screen on the car's screen. Android asks first, on the phone.
- `ui/TestDriveCard.kt`, `car/TestDrive.kt`: Settings > Test drive. Gear, pedals, lights and doors of a pretend car, to try the car screen.
- Text is in Source Sans 3 by Adobe (`res/font/source_sans.ttf`, SIL Open Font License, see `SOURCE_SANS_LICENSE.txt`).
- `car/VehicleFeed.kt`: receives speed, gear, battery and other values from another device on the same network, for example
  an app on your car's SDK or an OBD2 reader. Off by default. Protocol: `VEHICLE_FEED.md`; example sender: `vehicle-feed-example.py`.
- `ui/car/LunaSettingsScreen.kt`: the settings in the car, in the same Figma style.
- `ui/ConnectScreen.kt`: new first page of the phone app; the phone app uses Luna's grey colors.
- Removed the update checker (it pointed at F-Auto's releases), unused code and unused texts.

## Map

The dock's own two apps are **Map** and **LunaCast**; everything else is under All apps. "Map" is a placeholder until LunaMaps: it shows
where you are, and gives no directions. For those, open a navigation app from All apps.

Without a downloaded map it loads tiles from openstreetmap.org and keeps them for a week. Those servers are run by volunteers, under a
[usage policy](https://operations.osmfoundation.org/policies/tiles/): fine for trying this yourself, but use another tile server before you
give the app to many people. © OpenStreetMap contributors, ODbL.

## Not imported

The desktop car simulator (`headunit/`), the Xposed module, the second upstream copy of AARE, CI files, docs and
`extract_key.py`.

## Try it without a car

Open "Luna Auto" on the phone and tap **Preview**. Settings > **Test drive** gives the preview a car to show.
