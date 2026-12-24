#!/usr/bin/env python3
"""Drives the real window: every shape from the mockup, and what must survive between them.

    linux/tests/window.py path/to/fluidcamera [folder for screenshots]

Needs a display (scripts/test.sh starts a virtual one with a window manager and its own D-Bus) and a build with
`--features testing`. Cameras, pictures and the microphone are made up; nothing real is opened."""
import os, subprocess, sys, threading, time
from app import App

WINDOWS = os.name == "nt"
if WINDOWS:
    import ctypes
    KEYS = {"space": 0x20, "Escape": 0x1B, "Right": 0x27, "plus": 0xBB, "minus": 0xBD, "comma": 0xBC}

    def type_text(text):
        for c in text:
            press_key(c)

    def press_key(k):
        code = KEYS.get(k) or ord(k.upper())
        # "+" is Shift and the = key.
        for key, up in ([(0x10, 0)] if k == "plus" else []) + [(code, 0), (code, 2)] + ([(0x10, 2)] if k == "plus" else []):
            ctypes.windll.user32.keybd_event(key, 0, up, 0)
        time.sleep(0.05)
else:
    def type_text(text):
        subprocess.run(["xdotool", "type", text], check=True)

    def press_key(k):
        subprocess.run(["xdotool", "key", k], check=True)

EXE, SHOTS = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else None)
SHAPES = {"narrow-tall": (400, 740), "medium": (740, 760), "wide": (1080, 680), "very-wide": (1640, 760), "short-wide": (860, 440), "very-short": (640, 340)}
WANT = {"narrow-tall": "stack", "medium": "mid", "wide": "side", "very-wide": "side", "short-wide": "side", "very-short": "side"}

# Every button that is shown: its name and box, to find ones that are cut off or on top of each other.
BUTTONS = """(function() { const out = []; const walk = i => { if (!i.visible || i.opacity === 0) return;
  if (i.tapped !== undefined && i.label && i.width > 0) { const p = i.mapToItem(null, 0, 0); out.push([i.label, p.x, p.y, i.width, i.height, i.enabled]) }
  for (let n = 0; n < i.children.length; n++) walk(i.children[n]) }; walk(camera); return out })()"""


def resize(a, w, h):
    a.js(f"(function(){{ win.width = {w}; win.height = {h - 32} }})()")
    a.until(f"win.width === {w} && win.height === {h - 32}")
    time.sleep(0.25)


def shapes(a):
    for name, (w, h) in SHAPES.items():
        resize(a, w, h)
        assert a.get("camera.at.shape.name") == WANT[name], name
        boxes = a.get(BUTTONS)
        labels = [b[0] for b in boxes]
        # The same things can be done in every shape, directly or one panel away.
        for must in ("Take photo", "Captures", "Next camera", "Settings"):
            assert must in labels, f"{name}: no {must} in {labels}"
        assert "Mode" in labels if name == "very-short" else "Background" in labels, name
        assert "Camera controls" in labels or name == "very-wide", name
        inner = [b for b in boxes if b[0] not in ("Normal", "Night", "Document", "Burst", "Background")]  # these scroll
        for l, x, y, bw, bh, _ in inner:
            in_dock = name == "very-wide" and x > w - 320
            assert x >= 0 and x + bw <= w + 0.5 and (in_dock or (y >= 0 and y + bh <= h - 32 + 0.5)), f"{name}: {l} is cut off"
        for i, p in enumerate(inner):
            for q in inner[i + 1:]:
                over = min(p[1] + p[3], q[1] + q[3]) - max(p[1], q[1]) > 1 and min(p[2] + p[4], q[2] + q[4]) - max(p[2], q[2]) > 1
                assert not over, f"{name}: {p[0]} lies on {q[0]}"
        if SHOTS:
            os.makedirs(SHOTS, exist_ok=True)
            a.shot(os.path.join(SHOTS, name + ".png"))
        print("  ok", name)


def survives_resizing(a):
    """A recording, the zoom, an open setting, a selection and typed text stay when the window changes shape."""
    a.js("Store.set({ category: 'video', mode: 'video' })")
    a.js("Store.set({ zoom: 2.5 })")
    a.js("win.shoot()")
    a.until("Store.rec && Store.seconds >= 1")
    for w, h in SHAPES.values():
        resize(a, w, h)
        assert a.get("!!Store.rec && Store.zoom === 2.5")
    assert a.get("Store.seconds") >= 2
    a.js("win.shoot()")
    a.until("!Store.rec && Store.latest.length > 0")
    a.js("win.screen = 'gal'")
    a.until("captures.item && captures.item.path")
    chosen = a.get("captures.item.path")
    for w, h in SHAPES.values():
        resize(a, w, h)
        assert a.get("captures.item.path") == chosen
    a.js("(function(){ win.section = 'privacy'; win.screen = 'set'; win.ask = 'lock' })()")
    time.sleep(0.2)
    type_text("48")
    for w, h in SHAPES.values():
        resize(a, w, h)
        assert a.get("win.section === 'privacy' && win.activeFocusItem.text === '48'")
    a.js("(function(){ win.ask = ''; win.screen = 'cam' })()")
    a.js("Store.set({ category: 'photo', mode: 'photo', zoom: 1 })")
    a.until("Store.live")
    print("  ok nothing is lost while resizing")


def grab(a, path, box, size="320x180"):
    """The part of the window in `box`, small, for comparing."""
    a.shot("/tmp/grab.png")
    x, y, w, h = [round(v) for v in box]
    subprocess.run(["convert", "/tmp/grab.png", "-crop", f"{w}x{h}+{x}+{y}", "+repage", "-resize", size + "!", path], check=True)


def difference(one, two, size="320x180"):
    """0 is the same picture, 1 is black against white."""
    subprocess.run(["convert", two, "-resize", size + "!", "/tmp/two.png"], check=True)
    r = subprocess.run(["compare", "-metric", "RMSE", one, "/tmp/two.png", "null:"], capture_output=True, text=True)
    return float(r.stderr.split("(")[1].split(")")[0])


PREVIEW = """(function() { const find = i => { if (i.codeTapped !== undefined && i.count !== undefined && i.ratio !== undefined) return i;
  for (let n = 0; n < i.children.length; n++) { const r = find(i.children[n]); if (r) return r } return null };
  const p = find(camera), q = p.mapToItem(null, 0, 0); return [q.x, q.y, p.width, p.height] })()"""


def xdo(*args):
    if not WINDOWS:
        subprocess.run(["xdotool", *map(str, args)], check=True)
        return
    # What the tests use of xdotool, with Windows' own calls.
    user, what = ctypes.windll.user32, args[0]
    down, up = {1: (0x02, 0x04), 2: (0x20, 0x40)}.get(args[-1], (0, 0))
    if what == "mousemove":
        user.SetCursorPos(args[1], args[2])
    elif what == "key":
        press_key(args[1])
    elif what == "mousedown":
        user.mouse_event(down, 0, 0, 0, 0)
    elif what == "mouseup":
        user.mouse_event(up, 0, 0, 0, 0)
    elif args[-1] in (4, 5):
        user.mouse_event(0x800, 0, 0, 120 if args[-1] == 4 else -120, 0)
    else:
        for _ in range(args[2] if "--repeat" in args else 1):
            user.mouse_event(down, 0, 0, 0, 0)
            user.mouse_event(up, 0, 0, 0, 0)
            time.sleep(0.06)
    time.sleep(0.02)


def mouse(a, x, y):
    ox, oy = a.get("[win.x, win.y]")
    xdo("mousemove", round(ox + x), round(oy + y))
    time.sleep(0.05)


def last_frame(video, out):
    for f in os.listdir("/tmp"):
        if f.startswith("frame-"):
            os.remove("/tmp/" + f)
    subprocess.run(["gst-launch-1.0", "-q", "uridecodebin", f"uri=file://{video}", "!", "videoconvert", "!", "pngenc", "compression-level=1", "!", "multifilesink",
                    "location=/tmp/frame-%05d.png", "max-files=2"], check=True, stderr=subprocess.DEVNULL)
    os.replace("/tmp/" + max(f for f in os.listdir("/tmp") if f.startswith("frame-")), out)


def zoom_while_taking(a):
    """Every way to zoom, in every shape; and what is saved is what was shown, in every mode."""
    a.js("Store.set({ category: 'photo', mode: 'photo', camera: 'test:Laptop webcam' })")
    a.until("Store.live && Store.camera === 'test:Laptop webcam'")
    for name, (w, h) in SHAPES.items():
        resize(a, w, h)
        a.js("Store.set({ zoom: 1 })")
        x, y, pw, ph = a.get(PREVIEW)
        mouse(a, x + pw / 2, y + ph / 2)
        xdo("click", 4)
        a.until("Store.zoom > 1.1")
        xdo("click", 5)
        a.until("Store.zoom < 1.05")
        xdo("key", "plus")
        a.until("Store.zoom === 1.25")
        xdo("key", "minus")
        a.until("Store.zoom === 1")
        a.js(f"pinch {x + pw / 2} {y + ph / 2} 60 180 0 0")
        time.sleep(0.3)
        got = a.get("Store.zoom")
        assert 1.8 < got < 3.2, f"{name}: two fingers gave {got}"
        if name in ("short-wide", "very-short"):
            a.js("win.panel = 'controls'")
        time.sleep(0.2)
        two = [b for b in a.get(BUTTONS) if b[0] == "2×" and b[5]]
        assert two, f"{name}: no 2× button"
        mouse(a, two[0][1] + two[0][3] / 2, two[0][2] + two[0][4] / 2)
        xdo("click", 1)
        a.until("Store.zoom === 2")
        a.js("win.panel = ''")
    print("  ok zooming by wheel, keys, two fingers and buttons in every shape")
    if WINDOWS:
        # Comparing pictures needs ImageMagick and gst-launch, and that code is the same everywhere. This only leaves
        # another photo and a video for the next test.
        n = a.get("Store.call('captures').length")
        a.js("win.shoot()")
        a.until(f"Store.call('captures').length > {n}")
        a.js("Store.set({ category: 'video', mode: 'video', zoom: 1 })")
        a.until("Store.live && Store.mode === 'video'")
        n = a.get("Store.call('captures').length")
        a.js("win.shoot()")
        a.until("Store.rec && Store.seconds >= 2")
        a.js("win.shoot()")
        a.until(f"!Store.rec && Store.call('captures').length > {n}")
        a.js("Store.set({ category: 'photo', mode: 'photo' })")
        a.until("Store.live")
        return

    resize(a, 1080, 680)
    a.js("Store.setting('mirror', false)")
    a.js("Store.setting('enhance', false)")
    a.js("Store.setting('minimise', false)")
    a.js("Store.setting('every', 1)")

    def newest(before):
        a.until(f"Store.call('captures').length > {before}")
        time.sleep(0.4)
        return a.get("Store.call('captures')[0].path")

    def shown(path):
        time.sleep(0.4)
        box = a.get(PREVIEW)
        # Without the timer or hint at the top, which isn't part of the picture.
        grab(a, path, (box[0], box[1] + box[3] * 0.15, box[2], box[3] * 0.85))

    def compare(name, path):
        subprocess.run(["convert", path, "-gravity", "South", "-crop", "100%x85%+0+0", "+repage", "/tmp/saved.png"], check=True)
        d = difference("/tmp/shown.png", "/tmp/saved.png")
        assert d < 0.06, f"{name}: the saved picture differs from the zoomed preview by {d:.3f}"

    for mode, zoom, dual in (("photo", 2.7, 0), ("night", 1.9, 0), ("burst", 3.4, 0), ("photo", 2.2, 1), ("photo", 2.2, 2)):
        a.js(f"Store.set({{ mode: '{mode}', zoom: {zoom}, dual: {dual} }})")
        a.until("Store.live")
        time.sleep(1.2 if dual else 0.3)
        shown("/tmp/shown.png")
        n = a.get("Store.call('captures').length")
        a.js("win.shoot()")
        # Night only brightens; the shape of the picture is what counts.
        path = newest(n)
        if mode == "night":
            for f in ("/tmp/shown.png", path):
                subprocess.run(["convert", f, "-colorspace", "Gray", "-equalize", "/tmp/eq" + os.path.basename(f).replace("jpg", "png")], check=True)
            os.replace("/tmp/eqshown.png", "/tmp/shown.png")
            subprocess.run(["convert", path, "-gravity", "South", "-crop", "100%x85%+0+0", "+repage", "-colorspace", "Gray", "-equalize", "/tmp/saved.png"], check=True)
            assert difference("/tmp/shown.png", "/tmp/saved.png") < 0.15, "night"
        else:
            compare(f"{mode}, dual {dual}", path)
        time.sleep(0.6)
    a.js("Store.set({ dual: 0 })")
    print("  ok zoomed photos are saved as shown (photo, night, burst, two cameras)")

    # Videos: started at one zoom, changed while recording; the last picture has to match the last preview.
    for mode, cam in (("video", "Laptop webcam"), ("lapse", "Laptop webcam"), ("slow", "Desk camera"), ("bg", "Laptop webcam")):
        a.js(f"Store.set({{ camera: 'test:{cam}' }})")
        a.js(f"Store.set({{ category: 'video', mode: '{mode}', zoom: 1 }})")
        a.until(f"Store.live && Store.mode === '{mode}'")
        n = a.get("Store.call('captures').length")
        a.js("win.shoot()")
        a.until("Store.rec && Store.seconds >= 1")
        box = a.get(PREVIEW)
        mouse(a, box[0] + box[2] / 2, box[1] + box[3] / 2)
        for _ in range(4):
            xdo("click", 4)
        a.until("Store.zoom > 2")
        shown("/tmp/shown.png")
        time.sleep(1.5)
        a.js("win.shoot()")
        a.until("!Store.rec")
        last_frame(newest(n), "/tmp/last.png")
        compare("video " + mode, "/tmp/last.png")
    print("  ok zooming while recording is in the file (video, timelapse, slow motion, background)")

    a.js("Store.set({ camera: 'test:Laptop webcam' })")
    a.js("Store.set({ category: 'photo', mode: 'bg', zoom: 3 })")
    a.until("Store.live")
    shown("/tmp/shown.png")
    n = a.get("Store.call('captures').length")
    a.js("win.shoot()")
    path = newest(n)
    a.js("win.shoot()")
    a.until("!Store.rec")
    compare("background photo", path)

    # A zoomed document: the outline lies on the page, and the page is found in the zoomed picture.
    a.js("Store.set({ camera: 'test:Desk camera' })")
    a.js("Store.set({ mode: 'doc', zoom: 1.1 })")
    a.until("Store.live && Store.page")
    time.sleep(0.6)
    want = a.get("Store.page.map(c => [(c[0] - .5) * 1.1 + .5, (c[1] - .5) * 1.1 + .5])")
    a.js("win.shoot()")
    a.until("win.screen === 'doc' && Store.pages.length === 1")
    for p, q in zip(want, a.get("Store.pages[0].quad")):
        assert abs(p[0] - q[0]) < 0.03 and abs(p[1] - q[1]) < 0.03, (want, a.get("Store.pages[0].quad"))
    a.js("Store.call('drop-pages')")
    a.js("win.screen = 'cam'")
    a.js("Store.set({ camera: 'test:Laptop webcam' })")
    a.js("Store.set({ mode: 'photo', zoom: 1 })")
    a.until("Store.live")
    print("  ok background photos and documents while zoomed")


def zoom_in_captures(a):
    """Looking closely at a capture: limits, every input, and a fresh start for the next one."""
    a.js("win.screen = 'gal'")
    a.js("captures.item.tab = 'photo'")
    a.until("captures.item.item && captures.item.zoomer.usable")
    Z = "captures.item.zoomer"
    state = lambda: a.get(f"[{Z}.by, {Z}.px * {Z}.size.w, {Z}.py * {Z}.size.h, {Z}.size.w, {Z}.size.h, {Z}.width, {Z}.height]")

    def inside(where):
        z, x, y, w, h, vw, vh = state()
        assert 1 <= z <= 10, (where, z)
        assert abs(x) <= max(0, (w * z - vw) / 2) + 0.6 and abs(y) <= max(0, (h * z - vh) / 2) + 0.6, (where, state())

    def middle(dx=0.0, dy=0.0):
        p = a.get(f"(function(){{ const p = {Z}.mapToItem(null, 0, 0); return [p.x, p.y, {Z}.width, {Z}.height] }})()")
        return p[0] + p[2] * (0.5 + dx), p[1] + p[3] * (0.5 + dy)

    for name, (w, h) in SHAPES.items():
        resize(a, w, h)
        if not a.get("captures.item.viewing"):
            a.js("captures.item.open = true")
        a.until(f"{Z}.usable")
        a.js(f"{Z}.reset()")
        # The wheel zooms at the pointer: what is under it stays under it.
        fw, fh = state()[3:5]
        px, py = fw * 0.2, fh * 0.2
        cx, cy = middle()
        mouse(a, cx + px, cy + py)
        for _ in range(4):
            xdo("click", 4)
        a.until(f"{Z}.by > 2")
        z, x, y, *_, vw, vh = state()
        # (In the direction where the picture fills the window; in the other it stays centred until it does.)
        assert fw >= vw - 1 or fh >= vh - 1
        assert fw < vw - 1 or abs((px - x) / z - px) < 3, (name, state())
        assert fh < vh - 1 or abs((py - y) / z - py) < 3, (name, state())
        inside(name)
        for _ in range(12):
            xdo("click", 4)
        a.until(f"{Z}.by === 10")
        inside(name + " at 10×")
        # Dragging far beyond the edge stops at the edge.
        mx, my = middle()
        mouse(a, mx, my)
        xdo("mousedown", 1)
        for i in range(1, 6):
            mouse(a, mx + i * 20, my + i * 12)
        xdo("mouseup", 1)
        inside(name + " dragged")
        a.js(f"(function(){{ {Z}.px = 99; {Z}.settle() }})()")
        inside(name + " clamped")
        pill = a.get("(function(){ const out = []; const walk = i => { if (!i.visible) return; if (i.label && i.mark !== undefined && i.tapped !== undefined) { const p = i.mapToItem(null, 0, 0); out.push([p.x, p.y, i.width, i.height]) } for (let n = 0; n < i.children.length; n++) walk(i.children[n]) }; walk(captures.item.zoomer); return out })()")
        assert len(pill) == 3 and all(p[0] >= 0 and p[0] + p[2] <= w and p[1] + p[3] <= h - 32 for p in pill), (name, pill)
        a.js("captures.item.stepBack()")
        a.until(f"{Z}.by === 1")
        assert a.get("captures.item.viewing"), "Esc goes to Fit first"
    print("  ok zooming and panning a capture stays inside its edges in every shape")

    # Resizing keeps the zoom and the place.
    resize(a, 1640, 760)
    a.js(f"{Z}.to(4, Qt.point({Z}.size.w * .1, 0), false)")
    for w, h in SHAPES.values():
        resize(a, w, h)
        if a.get("captures.item.viewing"):
            assert abs(a.get(f"{Z}.by") - 4) < 0.01
            inside("resized")
    resize(a, 1080, 680)
    a.js(f"{Z}.reset()")

    cx, cy = middle(0.1, 0.1)
    mouse(a, cx, cy)
    xdo("click", "--repeat", 2, "--delay", 60, 1)
    a.until(f"Math.abs({Z}.by - 2.5) < .01")
    a.until("captures.item.sharper || !captures.item.canSharpen")
    if SHOTS:
        a.shot(os.path.join(SHOTS, "zoomed-capture.png"))
    time.sleep(0.5)
    xdo("click", "--repeat", 2, "--delay", 60, 1)
    a.until(f"{Z}.by === 1")
    xdo("key", "plus")
    a.until(f"{Z}.by === 1.5")
    xdo("key", "0")
    a.until(f"{Z}.by === 1")
    xdo("key", "plus")
    a.until(f"{Z}.by === 1.5")
    xdo("click", 2)
    a.until(f"{Z}.by === 1")
    a.js(f"pinch {cx} {cy} 60 180 40 0")
    a.until(f"{Z}.by > 1.8 && {Z}.by < 4")
    inside("pinched")
    before = a.get("captures.item.path")
    xdo("key", "Right")
    a.until(f"captures.item.path !== {before!r}")
    assert a.get(f"{Z}.by") == 1, "the next capture starts at Fit"
    print("  ok double-click, keys, middle button, two fingers; the next capture starts at Fit")

    # Videos: a click plays or pauses, a drag doesn't, and the pill stays clear of the progress bar.
    a.js("captures.item.tab = 'video'")
    a.until(f"captures.item.item && captures.item.item.video && {Z}.usable")
    cx, cy = middle(0.15, -0.2)
    mouse(a, cx, cy)
    xdo("click", 1)
    a.until("captures.item.playing")
    xdo("click", 1)
    a.until("!captures.item.playing")
    for _ in range(4):
        xdo("click", 4)
    a.until(f"{Z}.by > 2")
    xdo("mousedown", 1)
    for i in range(1, 6):
        mouse(a, cx - i * 15, cy)
    xdo("mouseup", 1)
    time.sleep(0.3)
    assert not a.get("captures.item.playing"), "a drag is not a click"
    assert a.get(f"{Z}.px") < 0
    inside("video")
    assert a.get("captures.item.pillClear"), "the pill covers the progress bar"
    a.js("captures.item.tab = 'all'")
    assert a.get(f"{Z}.by") == 1
    xdo("key", "Escape")
    a.until("win.screen === 'cam' && Store.live")
    print("  ok videos zoom too, and a drag doesn't play them")


def keys(a):
    resize(a, 1080, 680)
    press = lambda k: (press_key(k), time.sleep(0.25))
    a.js("win.requestActivate()")
    n = a.get("Store.call('captures').length")
    press("space")
    a.until(f"Store.call('captures').length === {n + 1}")
    press("g"); assert a.get("Store.settings.grid") is True
    press("g")
    press("v"); a.until("Store.category === 'video'")
    press("p"); a.until("Store.category === 'photo'")
    press("c"); a.until("Store.camera === 'test:Desk camera'")
    press("c")
    press("plus"); assert a.get("Store.zoom") > 1
    press("minus")
    press("comma"); assert a.get("win.screen") == "set"
    press("Escape"); assert a.get("win.screen") == "cam"
    press("o"); assert a.get("win.screen") == "gal"
    press("Escape")
    a.until("Store.live")
    print("  ok keyboard")


class Notes:
    """Stands in for the desktop's notification service."""
    def __init__(self):
        import gi
        from gi.repository import Gio, GLib
        self.GLib, self.seen = GLib, []
        xml = """<node><interface name='org.freedesktop.Notifications'><method name='Notify'><arg type='s' direction='in'/><arg type='u' direction='in'/>
          <arg type='s' direction='in'/><arg type='s' direction='in'/><arg type='s' direction='in'/><arg type='as' direction='in'/><arg type='a{sv}' direction='in'/>
          <arg type='i' direction='in'/><arg type='u' direction='out'/></method><method name='CloseNotification'><arg type='u' direction='in'/></method>
          <signal name='ActionInvoked'><arg type='u'/><arg type='s'/></signal></interface></node>"""
        self.bus = Gio.bus_get_sync(Gio.BusType.SESSION)
        def call(c, s, p, i, m, args, inv):
            if m == "Notify":
                v = args.unpack()
                self.seen.append({"title": v[3], "body": v[4], "actions": v[5][::2], "stay": v[6].get("resident", False)})
                inv.return_value(GLib.Variant("(u)", (7,)))
            else:
                self.seen.append({"title": None})
                inv.return_value(None)
        self.bus.register_object("/org/freedesktop/Notifications", Gio.DBusNodeInfo.new_for_xml(xml).interfaces[0], call, None, None)
        Gio.bus_own_name_on_connection(self.bus, "org.freedesktop.Notifications", 0, None, None)
        threading.Thread(target=GLib.MainLoop().run, daemon=True).start()
    def press(self, action):
        self.bus.emit_signal(None, "/org/freedesktop/Notifications", "org.freedesktop.Notifications", "ActionInvoked", self.GLib.Variant("(us)", (7, action)))
    def wait(self, title):
        end = time.time() + 12
        while time.time() < end:
            for n in self.seen:
                if n["title"] == title:
                    return n
            time.sleep(0.05)
        raise AssertionError(f"no notification {title!r}; saw {self.seen}")


def background():
    notes = Notes()
    a = App(EXE, desktop=True)
    a.until("Store.live")
    a.js("Store.set({ category: 'video', mode: 'bg' })")
    a.js("win.shoot()")
    n = notes.wait("Background video running")
    assert n["actions"] == ["stop", "photo", "default"] and n["stay"], n
    a.until("win.away && Store.seconds >= 1")
    a.until("win.miniOpen")
    print("  ok background video runs minimised, with a notification and the mini preview")
    notes.press("photo")
    a.until("Store.latest.length === 1")
    assert a.get("!!Store.rec"), "the photo didn't stop the video"
    # A second start hands its wish to the running copy and ends.
    r = subprocess.run([EXE, "--bg-video"], timeout=10, env=dict(os.environ, HOME=a.home))
    assert r.returncode == 0
    notes.wait("Background capture saved")
    a.until("!Store.rec && !Store.live")
    print("  ok the taskbar action stops it, and the camera is off while minimised")
    notes.seen.clear()
    subprocess.run([EXE, "--bg-photos"], timeout=10, env=dict(os.environ, HOME=a.home))
    notes.wait("Background photos running")
    notes.press("default")
    a.until("!win.away && !win.miniOpen")
    a.js("win.close()")
    a.until("win.ask === 'close'")
    assert a.get("!!Store.rec"), "closing asks first and keeps recording"
    a.js("dialog.stopAndQuit()")
    a.p.wait(15)
    left = [f for d, _, fs in os.walk(os.path.join(a.home, ".local/share/fluidcamera/background")) for f in fs]
    assert sum(f.endswith((".mp4", ".webm")) for f in left) == 1 and any(f.endswith(".jpg") for f in left), left
    assert subprocess.run(["pgrep", "-x", "fluidcamera"], capture_output=True).returncode == 1, "nothing keeps running"
    print("  ok closing asks, saves and leaves nothing running")
    a.quit()


def background_on_windows():
    """As above, but Windows' notifications can't be stood in for, so this goes through second starts."""
    a = App(EXE, desktop=True)
    a.until("Store.live")
    a.js("Store.set({ category: 'video', mode: 'bg' })")
    a.js("win.shoot()")
    a.until("win.away && Store.seconds >= 1")
    a.until("win.miniOpen")
    again = lambda what: subprocess.run([EXE, what], timeout=20, env=dict(os.environ, FLUIDCAMERA_HOME=a.home)).returncode
    assert again("--photo") == 0
    a.until("Store.latest.length === 1")
    assert a.get("!!Store.rec"), "the photo didn't stop the video"
    assert again("--bg-video") == 0
    a.until("!Store.rec && !Store.live")
    print("  ok background video runs minimised, and the taskbar actions reach it")
    a.js("Store.call('shortcuts')")
    a.until("Store.keys.photo === 'Ctrl+Alt+Shift+P' && Store.settings.shortcuts")
    down = [0x11, 0x12, 0x10, ord("B")]
    for k, up in [(k, 0) for k in down] + [(k, 2) for k in reversed(down)]:
        ctypes.windll.user32.keybd_event(k, 0, up, 0)
    a.until("Store.rec && Store.rec.kind === 'photo'")
    print("  ok global shortcuts")
    a.js("bring()")
    a.until("!win.away && !win.miniOpen")
    a.js("win.close()")
    a.until("win.ask === 'close'")
    assert a.get("!!Store.rec"), "closing asks first and keeps recording"
    a.js("dialog.stopAndQuit()")
    assert a.p.wait(20) == 0
    left = os.listdir(os.path.join(a.home, "d", "fluidcamera", "background"))
    assert sum(f.endswith((".mp4", ".webm")) for f in left) == 1 and any(f.endswith(".jpg") for f in left), left
    print("  ok closing asks, saves and ends")
    log = a.errors()
    assert "notification:" not in log and "desktop:" not in log, log
    a.quit()


def shortcuts():
    """Global shortcuts, against a stand-in for the desktop's portal."""
    from gi.repository import Gio, GLib
    bus = Gio.bus_get_sync(Gio.BusType.SESSION)
    face = "org.freedesktop.portal.GlobalShortcuts"
    path = "/org/freedesktop/portal/desktop"
    asked = []
    def answer(req, results):
        GLib.timeout_add(50, lambda: bus.emit_signal(None, req, "org.freedesktop.portal.Request", "Response", GLib.Variant("(ua{sv})", (0, results))) and False)
    def call(c, sender, p, i, m, args, inv):
        a = args.unpack()
        token = a[-1]["handle_token"]
        req = f"{path}/request/{sender[1:].replace('.', '_')}/{token}"
        if m == "CreateSession":
            answer(req, {"session_handle": GLib.Variant("s", path + "/session/x")})
        else:
            asked.extend(a[1])
            answer(req, {"shortcuts": GLib.Variant("a(sa{sv})", [(s[0], {"trigger_description": GLib.Variant("s", "Meta+Shift+" + s[0][0].upper())}) for s in a[1]])})
        inv.return_value(GLib.Variant("(o)", (req,)))
    xml = f"""<node><interface name='{face}'><method name='CreateSession'><arg type='a{{sv}}' direction='in'/><arg type='o' direction='out'/></method>
      <method name='BindShortcuts'><arg type='o' direction='in'/><arg type='a(sa{{sv}})' direction='in'/><arg type='s' direction='in'/><arg type='a{{sv}}' direction='in'/><arg type='o' direction='out'/></method>
      <property name='version' type='u' access='read'/></interface></node>"""
    bus.register_object(path, Gio.DBusNodeInfo.new_for_xml(xml).interfaces[0], call, lambda *_: GLib.Variant("u", 2), None)
    Gio.bus_own_name_on_connection(bus, "org.freedesktop.portal.Desktop", 0, None, None)
    a = App(EXE, desktop=True)
    a.until("Store.live")
    assert a.get("Store.call('can').shortcuts") is True
    a.js("Store.call('shortcuts')")
    a.until("Store.keys.photo === 'Meta+Shift+P'")
    assert [s[0] for s in asked] == ["photo", "bg-video", "bg-photos", "mini"], asked
    n = a.get("Store.latest.length")
    bus.emit_signal(None, path, face, "Activated", GLib.Variant("(osta{sv})", (path + "/session/x", "photo", 0, {})))
    a.until(f"Store.latest.length === {n + 1}")
    a.quit()
    print("  ok global shortcuts")


app = App(EXE)
app.until("Store.live")
shapes(app)
survives_resizing(app)
keys(app)
zoom_while_taking(app)
zoom_in_captures(app)
err = [l for l in app.errors().splitlines() if ".qml" in l]
app.quit()
assert not err, "\n".join(err)
if WINDOWS:
    background_on_windows()
else:
    background()
    shortcuts()
print("window tests passed")
