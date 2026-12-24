#!/usr/bin/env python3
"""The zoom and pan limits in linux/qml/Zoom.js, by numbers. zoom_limits.py path/to/fluidcamera (testing build)"""
import random, sys
from app import App

a = App(sys.argv[1])
a.until("Store.live")
a.js("win.screen = 'gal'")
L = lambda code: a.get("Zoom." + code)
assert L("fit(16/9, 1600, 1600)") == {"w": 1600, "h": 900} and L("fit(0.5, 1000, 1000)") == {"w": 500, "h": 1000}
assert L("limit({z: 99, x: 0, y: 0}, {w: 160, h: 90}, 160, 100).z") == 10
assert L("limit({z: 0.1, x: 5, y: 5}, {w: 160, h: 90}, 160, 100)") == {"z": 1, "x": 0, "y": 0}
assert L("limit({z: 1.02, x: 0, y: 0}, {w: 160, h: 90}, 160, 100).z") == 1
assert L("limit({z: NaN, x: 0, y: 0}, {w: 160, h: 90}, 160, 100).z") == 1
assert [L(f"text({z}, 'Fit')") for z in (1, 2.7, 9.96, 10)] == ["Fit", "2.7×", "10×", "10×"]
random.seed(7)
for _ in range(150):
    vw, vh, r = random.randint(100, 3000), random.randint(80, 2000), random.choice([16 / 9, 4 / 3, 1, 9 / 16, 0.7])
    s = L(f"fit({r}, {vw}, {vh})")
    size = f"{{w: {s['w']}, h: {s['h']}}}"
    p = {"z": 1, "x": 0, "y": 0}
    for _ in range(3):
        fx, fy = random.uniform(-vw / 2, vw / 2), random.uniform(-vh / 2, vh / 2)
        n = L(f"at({{z: {p['z']}, x: {p['x']}, y: {p['y']}}}, {random.uniform(0.5, 14)}, {{x: {fx}, y: {fy}}}, {{x: {fx}, y: {fy}}}, {size}, {vw}, {vh})")
        # No gap at any side: the picture covers the window, or is centred where it is smaller.
        for c, side, view in ((n["x"] * s["w"], s["w"] * n["z"], vw), (n["y"] * s["h"], s["h"] * n["z"], vh)):
            assert 1 <= n["z"] <= 10 and (abs(c) < 1e-6 if side <= view + 1e-6 else side / 2 - abs(c) >= view / 2 - 1e-3), (n, s, vw, vh)
        p = n
a.quit()
print("zoom limits passed")
