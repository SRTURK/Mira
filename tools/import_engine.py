"""Prepare pinned JCam 11.3 runtime inputs. No Python is shipped on the phone."""
from pathlib import Path
import argparse, hashlib, io, json, shutil, subprocess, urllib.request, zipfile
from compact import model_delta

project = Path(__file__).resolve().parents[1]
main = project / "app/src/main"
assets = main / "assets"
libs = main / "jniLibs/arm64-v8a"
cache = project / ".inputs"
sha = "21af2d0e9b127c621ba55b81931ef544138d707f6920ed68c7877998fbe797cc"

def valid(path, digest):
    if not path.is_file():
        return False
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest() == digest

def download(link, path, digest, member=None):
    if valid(path, digest):
        return
    path.parent.mkdir(exist_ok=True, parents=True)
    tmp = path.with_suffix(".part")
    with urllib.request.urlopen(link, timeout=120) as response, tmp.open("wb") as out:
        if member:
            with zipfile.ZipFile(io.BytesIO(response.read())) as z:
                out.write(z.read(member))
        else:
            shutil.copyfileobj(response, out)
    if not valid(tmp, digest):
        raise RuntimeError(f"SHA-256 mismatch for {path.name}")
    tmp.replace(path)

def prepare(apk, seed):
    if not valid(apk, sha):
        raise ValueError(f"Missing or incorrect JCam 11.3 APK at {apk}. Expected SHA-256 {sha}")
    assets.mkdir(parents=True, exist_ok=True)
    libs.mkdir(parents=True, exist_ok=True)
    needed = set("""libc++_shared libprism libonnxruntime libJCamN7 libJCamN7LiteRt
        libJCamN7Raw libJCamN7Worker libJCamNight libJCamDis libJCamDarktableAE
        libtensorflowlite_jni libqnn_delegate_jni""".split())
    (libs/"libJCamJsrMatch.so").unlink(missing_ok=True)
    with zipfile.ZipFile(apk) as z:
        seed_paths = ("assets/n7-nezha/", "assets/nezha112/prior/")
        for folder in seed_paths:
            for cached in (main/folder).glob("*.bin"):
                if not seed or folder+cached.name not in z.namelist():
                    cached.unlink()
        for key in z.namelist():
            name = key.split("/")[-1]
            if not name:
                continue
            if key.startswith("lib/arm64-v8a/") and (name[:-3] in needed or name.startswith(("libQnn","libLiteRt"))):
                out = libs / name
            elif key.startswith(seed_paths):
                if not seed:
                    continue
                out = main / key
            elif key == "assets/n7v5/prior-compatible.tflite":
                continue
            elif key.startswith(("assets/n7v5/", "assets/third-party/", "assets/notices/")) or name in (
                "lcnn.param","lcnn.bin","ncnn-license.txt","glslang-license.txt","srgb.icc",
                "ndk-runtime-notices.txt","third-party-notices.txt"):
                out = main / key
            else:
                continue
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(z.read(key))
        for name in z.namelist():
            if name.startswith("assets/spektra/") and not name.endswith("/"):
                dst = main / name
                dst.parent.mkdir(parents=True, exist_ok=True)
                dst.write_bytes(z.read(name))
        for kernel in ("raw", "edge", "highlight", "range"):
            name = "libjtl" + kernel + ".so"
            (libs/name).write_bytes(z.read("lib/arm64-v8a/" + name))
        jtl = zipfile.ZipFile(io.BytesIO(z.read("assets/jtl-runtime.zip")))
        (assets/"vivid").mkdir(exist_ok=True)
        for item in ("srgb.icc",):
            (assets/"vivid"/item).write_bytes(jtl.read("jtl/assets/"+item))
        for item in ("landscape_control.onnx", "portrait_control.onnx", "paired.bin"):
            (assets/"vivid"/item).write_bytes(jtl.read("jtl/assets/vivid/"+item))
        jsr = zipfile.ZipFile(io.BytesIO(z.read("assets/jsr-sf-runtime.zip")))
        (assets/"NEIF-LICENSE.txt").write_bytes(jsr.read("NEIF-LICENSE.txt"))
        delta = model_delta(z.read("assets/n7v5/prior.tflite"),z.read("assets/n7v5/prior-compatible.tflite"))
        (assets/"n7v5/prior.delta").write_bytes(delta)
    smali = cache/"smali"
    for d in json.loads(Path(__file__).with_name("dependencies.json").read_text()):
        dest = project/"app/libs" if "member" in d else smali
        download(d["url"], dest/d["destination"], d["sha256"], d.get("member"))
    subprocess.run(["java","-cp",str(smali/"*"),"org.jf.smali.Main","a","--api","29",
                    str(main/"smali"),"-o",str(assets/"sharpness.dex")],check=True)
    (assets/"engine.dex").unlink(missing_ok=True)
    print("JCam 11.3 inputs verified. Sharpness assembled from source.")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path, nargs="?")
    parser.add_argument("--nezha-seed", action="store_true", help="Include firmware-specific Xiaomi OS3.0.312 cache")
    args = parser.parse_args()
    source = args.apk or project.parent/"JCam-11.3-Night601750.apk"
    prepare(source, args.nezha_seed)
