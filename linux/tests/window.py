#!/usr/bin/env python3
"""Drives the real window: every shape from the mockup, and what must survive between them.

    linux/tests/window.py path/to/fluidcamera [folder for screenshots]

Needs a display (scripts/test.sh starts a virtual one with a window manager and its own D-Bus) and a build with
`--features testing`. Cameras, pictures and the microphone are made up; nothing real is opened."""
import os, subprocess, sys, threading, time
from app import App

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
    subprocess.run(["xdotool", "type", "48"], check=True)
    for w, h in SHAPES.values():
        resize(a, w, h)
        assert a.get("win.section === 'privacy' && win.activeFocusItem.text === '48'")
    a.js("(function(){ win.ask = ''; win.screen = 'cam' })()")
    a.js("Store.set({ category: 'photo', mode: 'photo', zoom: 1 })")
    a.until("Store.live")
    print("  ok nothing is lost while resizing")


def keys(a):
    resize(a, 1080, 680)
    press = lambda k: (subprocess.run(["xdotool", "key", k], check=True), time.sleep(0.25))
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
err = [l for l in app.errors().splitlines() if ".qml" in l]
app.quit()
assert not err, "\n".join(err)
background()
shortcuts()
print("window tests passed")
