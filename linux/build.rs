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

fn main() {
    let out = PathBuf::from(std::env::var_os("OUT_DIR").expect("set by cargo"));
    let mut qrc = String::from("<RCC><qresource prefix=\"/fc\">");
    let here = std::env::current_dir().expect("a folder");
    for f in shaders(&out).into_iter().chain([here.join("assets/icons.ttf"), here.join("../docs/images/logo.svg")]) {
        qrc += &format!("<file alias=\"{}\">{}</file>", f.file_name().expect("a name").to_string_lossy(), f.display());
    }
    qrc += "</qresource></RCC>";
    let qrc_file = out.join("fc.qrc");
    std::fs::write(&qrc_file, qrc).expect("write fc.qrc");

    let mut qml: Vec<PathBuf> = std::fs::read_dir("qml").expect("qml").flatten().map(|e| e.path()).collect();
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
            c.flag_if_supported("-Wall").flag_if_supported("-Wno-unused-parameter");
            if testing {
                c.define("FC_TESTING", None);
            }
        })
    };
    b.build();
    // The AppImage and the tarball bring their own libraries, next to the program.
    println!("cargo::rustc-link-arg-bins=-Wl,-rpath,$ORIGIN/../lib");
    println!("cargo::rustc-link-arg-bins=-Wl,--as-needed");
    for f in ["videoview", "frameart", "host"] {
        println!("cargo::rerun-if-changed=cpp/{f}.h");
        println!("cargo::rerun-if-changed=cpp/{f}.cpp");
    }
}
