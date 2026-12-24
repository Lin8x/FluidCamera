#!/usr/bin/env python3
"""Gets the part of GStreamer that FluidCamera needs on Windows: the program ships it, and links to it.

    python packaging/windows/gstreamer.py target/windows/gst

makes  bin/                 the libraries, and only those the plugins below need
       lib/gstreamer-1.0/   the plugins
       link/                import libraries for the linker (made from the DLLs), and link/env with the settings
                            that tell cargo about them, one NAME=value a line
Needs Microsoft's lib.exe on the PATH; on Linux, for a look at the result, MinGW's dlltool."""
import glob, os, shutil, struct, subprocess, sys, tempfile, zipfile

PLUGINS = """app audioconvert audioparsers audioresample audiotestsrc autodetect coreelements deinterlace imagefreeze isomp4 jpeg level libav
matroska mediafoundation multifile opus opusparse playback png typefindfunctions videoconvertscale videofilter
videoparsersbad videotestsrc volume vpx wasapi2""".split()
# What the Rust crates link to: cargo's name for it, the DLL, and the names the linker is given.
LINK = [("GLIB_2_0", "glib-2.0"), ("GIO_2_0", "gio-2.0"), ("GOBJECT_2_0", "gobject-2.0"), ("GSTREAMER_1_0", "gstreamer-1.0"), ("GSTREAMER_BASE_1_0", "gstbase-1.0"),
        ("GSTREAMER_VIDEO_1_0", "gstvideo-1.0"), ("GSTREAMER_APP_1_0", "gstapp-1.0")]


class Dll:
    """The two lists in a DLL that matter here."""
    def __init__(self, path):
        self.b = open(path, "rb").read()
        pe = struct.unpack_from("<I", self.b, 0x3C)[0]
        assert self.b[pe:pe + 4] == b"PE\0\0" and struct.unpack_from("<H", self.b, pe + 4)[0] == 0x8664, f"{path} isn't a 64-bit DLL"
        count, extra = struct.unpack_from("<H", self.b, pe + 6)[0], struct.unpack_from("<H", self.b, pe + 20)[0]
        self.dirs = pe + 24 + 112
        self.sections = [struct.unpack_from("<IIII", self.b, pe + 24 + extra + 40 * n + 8) for n in range(count)]

    def at(self, rva):
        for size, start, raw, where in self.sections:
            if start <= rva < start + max(size, raw):
                return where + rva - start
        raise ValueError(rva)

    def text(self, rva):
        p = self.at(rva)
        return self.b[p:self.b.index(b"\0", p)].decode()

    def exports(self):
        d = self.at(struct.unpack_from("<I", self.b, self.dirs)[0])
        n, names = struct.unpack_from("<I", self.b, d + 24)[0], self.at(struct.unpack_from("<I", self.b, d + 32)[0])
        return [self.text(r) for r in struct.unpack_from(f"<{n}I", self.b, names)]

    def needs(self):
        rva = struct.unpack_from("<I", self.b, self.dirs + 8)[0]
        p, out = self.at(rva) if rva else None, []
        while p is not None and (name := struct.unpack_from("<I", self.b, p + 12)[0]):
            out.append(self.text(name).lower())
            p += 20
        return out


def main(out):
    here = os.path.dirname(os.path.abspath(__file__))
    shutil.rmtree(out, ignore_errors=True)
    dirs = {n: os.path.join(out, *n.split("/")) for n in ("bin", "lib/gstreamer-1.0", "link")}
    for d in dirs.values():
        os.makedirs(d)
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run([sys.executable, "-m", "pip", "download", "-q", "--no-deps", "--only-binary=:all:", "--platform", "win_amd64", "--python-version", "3.12",
                        "--require-hashes", "-r", os.path.join(here, "gstreamer.txt"), "-d", tmp], check=True)
        libs, plugins = {}, {}
        # Closed before the folder is deleted, which Windows refuses otherwise.
        wheels = [zipfile.ZipFile(w) for w in glob.glob(os.path.join(tmp, "*.whl"))]
        for z in wheels:
            for n in z.namelist():
                name = n.rsplit("/", 1)[-1]
                if n.lower().endswith(".dll"):
                    (plugins if "/lib/gstreamer-1.0/" in n else libs)[name.lower()] = (z, n, name)

        def put(where, entry):
            z, n, name = entry
            to = os.path.join(where, name)
            with z.open(n) as a, open(to, "wb") as b:
                shutil.copyfileobj(a, b)
            return to

        todo = [put(dirs["lib/gstreamer-1.0"], plugins[f"gst{p}.dll"]) for p in PLUGINS]
        todo += [put(dirs["bin"], libs[f"{dll}-0.dll"]) for _, dll in LINK]
        have = {os.path.basename(p).lower() for p in todo}
        while todo:
            for n in Dll(todo.pop()).needs():
                if n in libs and n not in have:
                    have.add(n)
                    todo.append(put(dirs["bin"], libs[n]))
        for z in wheels:
            z.close()
    env = []
    for name, dll in LINK:
        d = os.path.join(dirs["link"], dll + ".def")
        with open(d, "w") as f:
            f.write(f"LIBRARY \"{dll}-0.dll\"\nEXPORTS\n" + "".join(f"  {e}\n" for e in Dll(os.path.join(dirs["bin"], f"{dll}-0.dll")).exports()))
        if os.name == "nt":
            subprocess.run(["lib", "/nologo", "/machine:x64", "/def:" + d, "/out:" + os.path.join(dirs["link"], dll + ".lib")], check=True, stdout=subprocess.DEVNULL)
        else:
            subprocess.run(["x86_64-w64-mingw32-dlltool", "-d", d, "-l", os.path.join(dirs["link"], f"lib{dll}.a")], check=True)
        env += [f"SYSTEM_DEPS_{name}_NO_PKG_CONFIG=1", f"SYSTEM_DEPS_{name}_LIB={dll}", f"SYSTEM_DEPS_{name}_SEARCH_NATIVE={os.path.abspath(dirs['link'])}"]
    with open(os.path.join(dirs["link"], "env"), "w") as f:
        f.write("\n".join(env) + "\n")
    size = sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(out) for f in fs if f.lower().endswith(".dll"))
    print(f"GStreamer: {len(have)} files, {size / 1e6:.0f} MB")


main(sys.argv[1])
