# Luna Auto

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
- LunaMaps, from the same APK, is the car's map (below). `ui/car/OfflineMapView.kt` draws downloaded countries with mapsforge, for
  where there is no network. Nothing here uses Google Play services.
- LunaCast (`mirror/`): shows the phone's screen on the car's screen. Android asks first, on the phone.
- AirPlay (`mirror/AirPlayScreen`): the screen an iPhone, iPad or Mac mirrors to the phone (`module/apple`), on the car's screen. The two have to be on the same Wi-Fi.
- Both pause while driving. "A passenger is watching" lifts that until the car disconnects; Passenger mode in the settings lifts every limit for good.
- Every connection to a car app names a session of its own (`CarAppConnection.connect`): with a shared one, a car that connected while the phone's preview was open got no map.
- `ui/TestDriveCard.kt`, `car/TestDrive.kt`: Settings > Test drive. Gear, pedals, lights and doors of a pretend car, to try the car screen.
- Text is in Source Sans 3 by Adobe (`res/font/source_sans.ttf`, SIL Open Font License, see `SOURCE_SANS_LICENSE.txt`).
- `car/VehicleFeed.kt`: receives speed, gear, battery and other values from another device on the same network, for example
  an app on your car's SDK or an OBD2 reader. Off by default. Protocol: `VEHICLE_FEED.md`; example sender: `vehicle-feed-example.py`.
- `ui/car/LunaSettingsScreen.kt`: the settings in the car, in the same Figma style.
- `ui/ConnectScreen.kt`: new first page of the phone app; the phone app uses Luna's grey colors.
- The question whether to trust a new head unit pops up (its own notification channel). Wireless needs Luna left out of any VPN on
  the phone: Android gives an app inside a VPN no other network (`EPERM`), and VPN apps leave out only Google's Android Auto by themselves.
- Removed the update checker (it pointed at F-Auto's releases), unused code and unused texts.

## Map

The dock's own two apps are **LunaMaps** and **LunaCast**; everything else is under All apps. LunaMaps runs like any other navigation app:
`host/CarAppCatalog.kt` finds its `CarMapsService`, `host/CarAppConnection.kt` connects to it with the Car App Library, and it draws its
map on a surface it gets from here. Search, routes, turns and the voice are LunaMaps' own; there is one trip, shared with the phone.

- The dashboard shows its map, which follows the car, with the next turn. A tap on it opens the app.
- It is the only map: `CarAppCatalog.otherMaps` (known navigation apps and every app that calls itself one) are left out of the car
  and of the phone's lists. LunaCast can still show one from the phone.
- `CarRuntime.LUNA_MAPS_ID` stands for it in saved orders and choices, because its package is Luna's own.
- The small pictures in the phone app show a card instead: they must not start a map or a trip.

**Offline map** is off. Switched on (Settings > Offline maps), it appears under All apps once a country is downloaded. It shows where you are, without
directions. Live tiles, where it has no file, come from openstreetmap.org and are kept for a week; those servers are run by volunteers,
under a [usage policy](https://operations.osmfoundation.org/policies/tiles/). © OpenStreetMap contributors, ODbL.

## Not imported

The desktop car simulator (`headunit/`), the Xposed module, the second upstream copy of AARE, CI files, docs and
`extract_key.py`.

## Try it without a car

Open "Luna Auto" on the phone and tap **Preview**. Settings > **Test drive** gives the preview a car to show.
