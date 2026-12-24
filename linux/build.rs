use cxx_qt_build::{CppFile, CxxQtBuilder, QmlFile, QmlModule};
use std::path::{Path, PathBuf};
use std::process::Command;

/// Compiles the preview's shaders with Qt's own tool, into Qt's resource system.
fn shaders(out: &Path) -> Vec<PathBuf> {
    let known = ["/usr/lib/qt6/bin/qsb", "/usr/lib64/qt6/bin/qsb", "/usr/lib/qt6/qsb"].map(PathBuf::from);
    let qsb = std::env::var_os("QSB").map(PathBuf::from).or_else(|| known.into_iter().find(|p| p.exists())).unwrap_or_else(|| "qsb".into());
    ["video.vert", "video.frag"]
        .into_iter()
        .map(|f| {
            let (from, to) = (Path::new("shaders").join(f), out.join(format!("{f}.qsb")));
            println!("cargo::rerun-if-changed={}", from.display());
            let ok = Command::new(&qsb).args(["--glsl", "100 es,120,150,300 es,330", "--hlsl", "50", "--msl", "12", "-b", "-o"]).arg(&to).arg(&from).status();
            assert!(ok.is_ok_and(|s| s.success()), "Qt's shader tool failed: install qt6-shadertools-dev (or set QSB)");
            to
        })
        .collect()
}

/// The icon, name and version that Windows shows for the .exe.
#[cfg(windows)]
fn about_the_program() {
    println!("cargo::rerun-if-changed=../packaging/windows/fluidcamera.ico");
    let mut r = winresource::WindowsResource::new();
    r.set_icon("../packaging/windows/fluidcamera.ico").set("ProductName", "FluidCamera").set("FileDescription", "FluidCamera").set("LegalCopyright", "Apache-2.0");
    r.compile().expect("the Windows resource compiler (rc.exe, from the Windows SDK)");
}

/// Where Qt keeps rhi/qrhi.h, which cpp/planes_d3d11.h needs. It fits only the Qt it came with, and that is the one the
/// Windows packages bring.
fn qt_private_headers() -> [PathBuf; 2] {
    let ask = |what: &str| {
        let o = Command::new(std::env::var("QMAKE").unwrap_or("qmake".into())).args(["-query", what]).output().expect("run qmake");
        String::from_utf8_lossy(&o.stdout).trim().to_string()
    };
    let gui = Path::new(&ask("QT_INSTALL_HEADERS")).join("QtGui").join(ask("QT_VERSION"));
    [gui.join("QtGui"), gui]
}

fn main() {
    if std::env::var("CARGO_CFG_TARGET_ENV").is_ok_and(|e| e == "msvc") {
        // Microsoft's compiler takes source files for the PC's old code page otherwise, and "×" becomes "Ã—".
        // SAFETY: nothing else runs yet.
        unsafe { std::env::set_var("CL", "/utf-8") };
    }
    let out = PathBuf::from(std::env::var_os("OUT_DIR").expect("set by cargo"));
    let mut qrc = String::from("<RCC><qresource prefix=\"/fc\">");
    let here = std::env::current_dir().expect("a folder");
    for f in shaders(&out).into_iter().chain([here.join("assets/icons.ttf"), here.join("../docs/images/logo.svg")]) {
        qrc += &format!("<file alias=\"{}\">{}</file>", f.file_name().expect("a name").to_string_lossy(), f.display());
    }
    qrc += "</qresource></RCC>";
    let qrc_file = out.join("fc.qrc");
    std::fs::write(&qrc_file, qrc).expect("write fc.qrc");

    // These become addresses inside the program, so they need "/" on Windows too.
    let mut qml: Vec<PathBuf> = std::fs::read_dir("qml").expect("qml").flatten().map(|e| format!("qml/{}", e.file_name().to_string_lossy()).into()).collect();
    qml.sort();
    let (js, qml): (Vec<_>, Vec<_>) = qml.into_iter().partition(|p| p.extension().is_some_and(|e| e == "js"));
    println!("cargo::rerun-if-changed=qml");
    let one = |p: &Path| std::fs::read_to_string(p).is_ok_and(|t| t.starts_with("pragma Singleton") || t.contains("\npragma Singleton"));
    let testing = std::env::var_os("CARGO_FEATURE_TESTING").is_some();
    let module = QmlModule::new("FluidCamera").depends(["QtQuick"]).qml_files(qml.iter().map(|p| QmlFile::from(p).singleton(one(p))));
    let b = CxxQtBuilder::new_qml_module(module)
        .file("src/bridge.rs")
        .cpp_file("cpp/videoview.h")
        .cpp_file("cpp/frameart.h")
        .cpp_file(CppFile::from("cpp/host.h"))
        .cpp_files(["cpp/videoview.cpp", "cpp/frameart.cpp", "cpp/host.cpp"])
        .qrc(&qrc_file)
        .qrc_resources(js)
        .qt_module("Quick")
        .qt_module("Gui");
    let b = if testing { b.qt_module("Test") } else { b };
    // SAFETY: only adds a define and warnings to the C++ compiler's command line.
    let b = unsafe {
        b.cc_builder(move |c| {
            // Windows' headers define min and max as macros otherwise.
            if std::env::var("CARGO_CFG_WINDOWS").is_ok() {
                c.define("NOMINMAX", None).define("WIN32_LEAN_AND_MEAN", None).includes(qt_private_headers());
            }
            c.flag_if_supported("-Wall").flag_if_supported("-Wno-unused-parameter");
            if testing {
                c.define("FC_TESTING", None);
            }
        })
    };
    b.build();
    if std::env::var("CARGO_CFG_WINDOWS").is_ok() {
        #[cfg(windows)]
        about_the_program();
    } else {
        // The AppImage and the tarball bring their own libraries, next to the program.
        println!("cargo::rustc-link-arg-bins=-Wl,-rpath,$ORIGIN/../lib");
        println!("cargo::rustc-link-arg-bins=-Wl,--as-needed");
    }
    for f in ["videoview", "frameart", "host"] {
        println!("cargo::rerun-if-changed=cpp/{f}.h");
        println!("cargo::rerun-if-changed=cpp/{f}.cpp");
    }
}
