"""Compare the packaged inference and registration components to the supplied APK."""
import hashlib
import io
import struct
import sys
from pathlib import Path
from zipfile import ZipFile
from compact import model_delta

project = Path(__file__).resolve().parents[1]
source = Path(sys.argv[1]) if len(sys.argv)>1 else project.parent/"JCam-11.3-Night601750.apk"
target = Path(sys.argv[2]) if len(sys.argv)>2 else project/"app/build/outputs/apk/release/app-release.apk"
with ZipFile(source) as original, ZipFile(target) as built:
    def digest(archive, key):
        with archive.open(key) as f:
            return hashlib.file_digest(f, "sha256").hexdigest()

    def weights(name):
        assert name not in built.namelist()
        parts = built.read(name+".planes")
        magic, size = struct.unpack_from(">4sI", parts)
        assert magic == b"MRW1" and size%4 == 0 and len(parts) == size+40
        result = bytearray(size)
        for offset in range(0, size, 1<<20):
            length = min(1<<20, size-offset)
            for lane in range(4):
                start = 8+offset+lane*(length//4)
                result[offset+lane:offset+length:4] = parts[start:start+length//4]
        assert hashlib.sha256(result).digest() == parts[-32:] == built.read(name+".sha256")
        return bytes(result)

    required = {
        "lib/arm64-v8a/" + name + ".so"
        for name in ("libJCamNight","libJCamN7", "libJCamN7Raw", "libJCamN7Worker", "libJCamN7LiteRt", "libprism", "libJCamDis",
                     "libJCamDarktableAE", "libtensorflowlite_jni", "libQnnTFLiteDelegate")
    }
    paths = {n for n in built.namelist() if n.startswith(("lib/", "assets/n7v5/", "assets/n7-nezha/", "assets/nezha112/prior/"))}
    assert required <= paths
    seeds = {name for name in original.namelist() if name.startswith(("assets/n7-nezha/", "assets/nezha112/prior/")) and name.endswith(".bin")}
    assert not seeds.intersection(paths) or seeds.issubset(paths), "Incomplete firmware cache"
    assert digest(built,"assets/n7v5/night601750.tflite")=="c5b0a6150e3d44497b5101828b241233e2f1445a1bab2283b78c0ef264579b6d"
    assert built.getinfo("assets/n7v5/night601750.tflite").compress_type==0
    paths.update(n for n in original.namelist() if n.startswith("assets/n7v5/"))
    compat = "assets/n7v5/prior-compatible.tflite"
    delta = "assets/n7v5/prior.delta"
    assert compat not in built.namelist() and "lib/arm64-v8a/libjtlmod046.so" not in paths
    prior = "assets/n7v5/prior.tflite"
    unpacked = weights(prior)
    assert unpacked == original.read(prior)
    assert built.read(delta) == model_delta(unpacked, original.read(compat))
    paths.difference_update({prior,prior+".planes",prior+".sha256"})
    del unpacked
    paths.difference_update({compat, delta})
    paths.update(["assets/srgb.icc", "assets/lcnn.bin", "assets/lcnn.param"])
    assert "assets/registration.zip" not in built.namelist()
    assert not any("libpython" in p or "openblas" in p for p in paths)
    assert {p for p in paths if "libjtl" in p} == {
        "lib/arm64-v8a/libjtl" + n + ".so" for n in ("raw","highlight","edge","range")
    }
    # Verify every loadable ARM64 ELF segment, including the C++ process and OpenCV.
    # QNN also ships signed Hexagon DSP binaries, which are not loaded by Android.
    count = 0
    for name in sorted(paths):
        if not name.endswith(".so"):
            continue
        elf = built.read(name)
        assert elf[:4] == b"\x7fELF"
        machine, = struct.unpack_from("<H", elf, 18)
        if machine == 164 and name.endswith("Skel.so"):
            continue
        assert elf[4:6] == b"\x02\x01" and machine == 183, name
        off, = struct.unpack_from("<Q", elf, 32)
        stride, n = struct.unpack_from("<HH", elf, 54)
        loads = 0
        for i in range(n):
            kind, _, start, addr, _, _, _, alignment = struct.unpack_from("<II6Q", elf, off + i * stride)
            if kind == 1:
                assert alignment >= 16384 and (addr - start) % 16384 == 0, name
                loads += 1
        assert loads, name
        count += 1
    print(count, "ARM64 ELF files aligned for 16 KiB pages")
    paths.remove("lib/arm64-v8a/libMiraAlign.so")
    worker = "lib/arm64-v8a/libMiraVivid.so"
    assert built.read(worker) == (project / "app/src/main/jniLibs/arm64-v8a/libMiraVivid.so").read_bytes()
    paths.remove(worker)
    bridge="lib/arm64-v8a/libmbraw.so"
    assert built.read(bridge)==(project/"app/src/main/jniLibs/arm64-v8a/libmbraw.so").read_bytes()
    paths.remove(bridge)
    with ZipFile(io.BytesIO(original.read("assets/jtl-runtime.zip"))) as jtl:
        for name in ("srgb.icc",):
            assert digest(jtl, "jtl/assets/"+name) == digest(built, "assets/vivid/"+name)
        for name in ("landscape_control.onnx", "portrait_control.onnx", "paired.bin"):
            path = "assets/vivid/" + name
            if name=="paired.bin":
                assert weights(path) == jtl.read("jtl/"+path)
            else:
                assert digest(jtl, "jtl/" + path) == digest(built, path), name
    for stock in ("kodak_portra_400", "kodak_ektar_100", "kodak_gold_200", "fujifilm_pro_400h"):
        path = "assets/spektra/profiles/" + stock + ".json"
        assert digest(original, path) == digest(built, path), stock
    for name,sha in (("bayer","0cb885f67d8d1fac3dc1ccc93b748275a7962ef22cd95259c6207a98b9e09e2f"),
                     ("tile","587ec20865d15228a674a53998db9c4fa2264af32fe56436a8f8a6d691c0fe0b")):
        assert hashlib.sha256(built.read("assets/vivid/"+name+".onnx")).hexdigest()==sha
    print("JTL spectral and four Spektrafilm profiles verified")
    film = "lib/arm64-v8a/libspektra.so"
    assert built.read(film) == (project / "app/src/main/jniLibs/arm64-v8a/libspektra.so").read_bytes()
    paths.remove(film)
    uc = "lib/arm64-v8a/libunicorn.so"
    assert built.read(uc) == (project / "app/src/main/jniLibs/arm64-v8a/libunicorn.so").read_bytes()
    paths.remove(uc)
    assert digest(built,"assets/spectral/meter.bin") == "b38850f7a79b1119f4a6f5b1c3a87046635b0b1f2fe8f11e7f4f1b5f18771f65"
    assert not any(n.lower().endswith((".dll",".exe")) for n in built.namelist())
    cv = "lib/arm64-v8a/libopencv_java4.so"
    assert built.read(cv) == (project / "app/src/main/jniLibs/arm64-v8a/libopencv_java4.so").read_bytes()
    paths.remove(cv)
    for key in sorted(paths):
        assert digest(original, key) == digest(built, key), key
    print(len(paths), "unmodified native libraries, models, kernels and profiles")
    assert "assets/engine.dex" not in built.namelist()
    assert not any("python" in key.lower() or key.endswith(".py") for key in built.namelist())
    assert built.read("assets/sharpness.dex") == (project / "app/src/main/assets/sharpness.dex").read_bytes()
    assert b"Lcom/prismraw/camera/N7Job;" in built.read("classes.dex")
    print("Compiled N7 and sharpness bytecode verified")
    assert "assets/secret.txt" not in built.namelist(), "Local configuration included. Do not distribute this APK."

