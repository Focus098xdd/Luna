# Luna Apple

AirPods (battery, ear detection, noise control) and an AirPlay receiver.

## Origin and license

GPL-3.0-or-later, like the rest of the app (see `LICENSE`).

- `io.github.jqssun.airplay` and `src/main/cpp`: from [android-airplay-server](https://github.com/jqssun/android-airplay-server)
  0.0.36 (commit `a46cca0`), GPL-3.0. Its package name is kept because the native code looks it up, and so updates can be copied over.
- `src/main/cpp/third_party/UxPlay`: [UxPlay](https://github.com/FDH2/UxPlay) `df67c21`, GPL-3.0, with that project's nine patches already applied.
- `third_party/libplist`: `f41b1ea`, LGPL-2.1-or-later. `third_party/openssl-cmake`: `4edd36a`, MIT.
- The formats of AirPods' messages were read from [LibrePods](https://github.com/librepods-org/librepods) and
  [CAPod](https://github.com/d4rken-org/capod); the test recordings are CAPod's (both GPL-3.0).

Changed for Luna: no FFmpeg (only the device's own audio decoders; senders are told if it has none for Apple Lossless),
and OpenSSL is downloaded from its official release, with a checked SHA-256, and linked statically.

UxPlay contains `playfair`, a reimplementation of the FairPlay handshake that Apple's senders insist on. Protected video still
doesn't play. Get advice before you distribute the app with it.

## Building

The first build downloads and compiles OpenSSL: it needs the internet, NDK 27.0.12077973, CMake 3.22.1, Python 3, Perl and make.
