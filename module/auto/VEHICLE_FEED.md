# Vehicle feed

How a device or app that reads your car (a car SDK, an OBD2 reader, a CAN box) gives Luna its values.
Turn it on in Luna on the phone: **Settings → Car data → Receive data from the car**. The page shows the address and the code.
A working sender: `vehicle-feed-example.py`.

## Connection

- TCP port **48620** on the phone, from the same local network or from the phone itself (`127.0.0.1`).
  It is announced over mDNS as `_luna-car._tcp`.
- Each message is one JSON object on one line, UTF-8, at most 8192 bytes.
- It listens while a car screen is running, or while Luna is open on the phone.

1. Luna sends `{"luna":1,"nonce":"…"}`.
2. The sender answers `{"auth":"…","name":"My box"}`. `auth` is HMAC-SHA256 in lower-case hex: the code is the key, the nonce text is the message.
3. Luna sends `{"ok":true}`, or `{"ok":false,"error":"wrong code"}` and hangs up.
4. The sender sends values, as many or as few per message as it likes. Send at least one message every 10 seconds (`{}` is enough),
   or Luna hangs up and clears the values.

Luna hangs up when its screen closes or restarts, so a sender should try again after a few seconds.
A newer sender with the right code replaces the current one.

## Values

| Key | Value |
|---|---|
| `make`, `model`, `year` | text, text, number |
| `speed_kmh`, `rpm` | number |
| `gear` | `"P"`, `"R"`, `"N"`, `"D"`, or a gear number from 1 |
| `parking_brake` | true / false |
| `fuel_percent`, `range_km`, `low_fuel` | fuel or drive battery: 0–100, km, true / false |
| `odometer_km`, `trip_km` | km (`trip_km` only together with `odometer_km`) |
| `outside_c`, `cabin_c`, `coolant_c` | °C |
| `battery_v` | 12 V battery, volts |
| `steering_deg` | steering wheel angle |
| `tires_kpa` | list, one per tyre |
| `hood_open`, `trunk_open`, `doors_open` | true / false; `doors_open` is a list: front left, front right, rear left, rear right |
| `headlights` | `"off"`, `"on"`, `"high"` |
| `brake_lights`, `fog_lights`, `reverse_lights` | true / false; without `reverse_lights`, gear `"R"` turns them on |
| `turn`, `hazard` | `"none"`, `"left"`, `"right"`; true / false |
| `trouble_codes` | list, like `["P0300"]` |

Unknown keys and values out of range are ignored. When the car also sends a value over Android Auto, the car's own is shown.

## Limits

- Receive only: Luna sends no commands to the car through this.
- It never changes the driving restrictions; those follow the car's own signal.
- The code keeps strangers from sending, but the values themselves are not encrypted: others on the same Wi-Fi could read them.
