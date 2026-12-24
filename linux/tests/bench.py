#!/usr/bin/env python3
"""Measures the real window with a made-up 1080p30 camera and prints JSON. Used by scripts/bench.sh linux.

    linux/tests/bench.py path/to/fluidcamera   (a release build with --features testing)"""
import json, os, statistics, sys, time
from app import App

EXE, TICK = sys.argv[1], os.sysconf("SC_CLK_TCK")
CAM = "Bench|USB · 1080p at 30|{}/scene-room.png|1920x1080@30".format(os.path.dirname(os.path.abspath(__file__)))


def cpu(pid):
    f = open(f"/proc/{pid}/stat").read().rsplit(")", 1)[1].split()
    return (int(f[11]) + int(f[12])) / TICK


def percent(a, seconds):
    x, t = cpu(a.p.pid), time.time()
    time.sleep(seconds)
    return round((cpu(a.p.pid) - x) / (time.time() - t) * 100, 1)


def memory(a):
    r = {l.split(":")[0]: int(l.split()[1]) / 1024 for l in open(f"/proc/{a.p.pid}/smaps_rollup") if l.endswith("kB\n")}
    return round(r["Private_Dirty"] + r["Private_Clean"], 1), round(r["Pss"], 1)


starts = []
for _ in range(5):
    t = time.time()
    a = App(EXE, cameras=CAM)
    while not a.get("Store.live"):
        time.sleep(0.005)
    starts.append((time.time() - t) * 1000)
    if len(starts) < 5:
        a.quit()
time.sleep(3)
r = {"start_ms": round(statistics.median(starts))}
r["preview_cpu_percent"] = percent(a, 4)
r["memory_mb"], r["memory_pss_mb"] = memory(a)
a.js("Store.set({ category: 'video', mode: 'video' })")
a.js("win.shoot()")
a.until("Store.rec && Store.seconds >= 1")
r["recording_cpu_percent"] = percent(a, 4)
r["memory_recording_mb"] = memory(a)[0]
a.js("win.shoot()")
a.until("!Store.rec")
a.js("win.screen = 'set'")
time.sleep(2)
r["idle_cpu_percent"] = percent(a, 4)
print(json.dumps(r))
a.quit()
