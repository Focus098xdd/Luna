#!/usr/bin/env python3
"""Sends made-up car data to Luna. Replace drive() with your car SDK's values. See VEHICLE_FEED.md.

    python3 vehicle-feed-example.py <phone address> <code> [seconds]
"""
import hashlib
import hmac
import itertools
import json
import math
import socket
import sys
import time


def connect(host, code, name="Example"):
    sock = socket.create_connection((host, 48620), timeout=10)
    lines = sock.makefile("rw", encoding="utf-8", newline="\n")
    nonce = json.loads(lines.readline())["nonce"]
    proof = hmac.new(code.encode(), nonce.encode(), hashlib.sha256).hexdigest()
    send(lines, {"auth": proof, "name": name})
    reply = json.loads(lines.readline())
    if not reply["ok"]:
        sys.exit("Luna refused: " + reply["error"])
    return lines


def send(lines, values):
    lines.write(json.dumps(values) + "\n")
    lines.flush()


def drive():
    for i in itertools.count():
        yield {"speed_kmh": round(60 + 30 * math.sin(i / 10), 1), "gear": "D", "fuel_percent": 81, "range_km": 325,
               "headlights": "on", "brake_lights": i % 30 < 6, "turn": "left" if i % 20 < 8 else "none", "doors_open": [i % 20 >= 10, i % 40 >= 30], "outside_c": 31, "battery_v": 12.6}


if __name__ == "__main__":
    end = time.time() + float(sys.argv[3]) if len(sys.argv) > 3 else math.inf
    values = drive()
    while time.time() < end:
        try:
            out = connect(sys.argv[1], sys.argv[2])
            while time.time() < end:
                send(out, next(values))
                time.sleep(0.5)
        except (OSError, ValueError) as e:  # Luna closed or not open yet: try again
            print("Not connected:", e)
            time.sleep(2)
