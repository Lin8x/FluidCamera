"""Starts the real app (built with --features testing) and drives it with JavaScript, for the window tests."""
import json, os, select, shutil, signal, subprocess, tempfile, time

HERE = os.path.dirname(os.path.abspath(__file__))
CAMERAS = (f"Laptop webcam|Built in · 1080p at 30|{HERE}/scene-room.png|1920x1080@30,1280x720@30;"
           f"Desk camera|USB · 4K at 30, 1080p at 120|{HERE}/scene-desk.png|3840x2160@30,1920x1080@60,1920x1080@120")


class App:
    def __init__(self, exe, cameras=CAMERAS, home=None, env=None, args=(), desktop=False):
        self.home = home or tempfile.mkdtemp(prefix="fc-ui-")
        e = dict(os.environ, HOME=self.home, XDG_RUNTIME_DIR=os.environ.get("XDG_RUNTIME_DIR") or self.home,
                 FLUIDCAMERA_REDUCE_MOTION="1", **(env or {}))
        for k in ("CONFIG", "DATA", "CACHE"):
            e.pop(f"XDG_{k}_HOME", None)
        if cameras is not None:
            e["FLUIDCAMERA_TEST_CAMERAS"] = cameras
        if not desktop:
            e["FLUIDCAMERA_NO_DESKTOP"] = "1"
        self.log = open(os.path.join(self.home, "log.txt"), "w+")
        self.p = subprocess.Popen([exe, *args], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=self.log, env=e, text=True, bufsize=1)

    def js(self, code, timeout=20):
        self.p.stdin.write(code.replace("\n", " ") + "\n")
        self.p.stdin.flush()
        end = time.time() + timeout
        while time.time() < end:
            if select.select([self.p.stdout], [], [], 0.1)[0]:
                line = self.p.stdout.readline()
                if line.startswith("> "):
                    r = line[2:].rstrip("\n")
                    assert not r.startswith("error:"), f"{code}\n{r}"
                    return r
                if not line:
                    break
        raise AssertionError(f"no answer to: {code}\n{self.errors()}")

    def get(self, code):
        return json.loads(self.js(f"JSON.stringify({code})") or "null")

    def until(self, code, timeout=12):
        end = time.time() + timeout
        while time.time() < end:
            if self.get(f"!!({code})"):
                return
            time.sleep(0.05)
        raise AssertionError(f"never true: {code}\n{self.errors()}")

    def shot(self, path):
        assert self.js("shot " + path) == "ok"

    def errors(self):
        self.log.flush()
        self.log.seek(0)
        return self.log.read()[-3000:]

    def quit(self, clean=True):
        try:
            self.p.stdin.close()
            self.p.wait(10)
        except Exception:
            self.p.send_signal(signal.SIGKILL)
        if clean:
            shutil.rmtree(self.home, ignore_errors=True)
