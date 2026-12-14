"""Link the arm64-v8a static archives from OpenCV-android-sdk 4.10.0.
Usage: python tools/link_opencv.py PATH_TO_NDK_CLANG++ PATH_TO_ARCHIVES
"""
from pathlib import Path
import hashlib
import sys
import subprocess
import tempfile

project = Path(__file__).resolve().parents[1]
output = project / "app/src/main/jniLibs/arm64-v8a/libopencv_java4.so"
libs = Path(sys.argv[2]).resolve()
hashes = {
    "libcpufeatures.a": "4ebc0428b42b95b5a32007ebc63424c4a34dcaf18f84460fdf737d31424e9e9e",
    "libittnotify.a": "567e7577eab9697f9d91fa3d7fb0281ef205e24cb35a0895c0350fc86e1acdea",
    "libopencv_core.a": "772098a3e2c0245ee83f53c3c8db636efdd651252da90ed4406d3b8bcc7be691",
    "libopencv_imgproc.a": "f80c8aa50a0d4e1c931e4893dc93bd51652eaf523a967c8860b00073aeb4dba9",
    "libtbb.a": "e28c151ae4369ceff5746d0cbe733c71bcbb94905100c9c14fb22fabbed23db5",
    "libtegra_hal.a": "b1cb0f94687ad8ced0f358e4f1339beef3c8f88f0e9f6a36c2acdaafd970313f",
}
for name, expected in hashes.items():
    assert hashlib.sha256((libs/name).read_bytes()).hexdigest() == expected, name

# The four OpenCV C++ symbols imported by libJCamN7.so.
symbols = ["_ZN2cv3MatC1EiiiPvm", "_ZN2cv3MatC1Ev", "_ZN2cv3MatD1Ev",
           "_ZN2cv6resizeERKNS_11_InputArrayERKNS_12_OutputArrayENS_5Size_IiEEddi"]
with tempfile.TemporaryDirectory() as tmp:
    exports = Path(tmp)/"exports.map"
    exports.write_text("{ global: " + "; ".join(symbols) + "; local: *; };")
    linked = Path(tmp)/output.name
    subprocess.run([sys.argv[1], "--target=aarch64-linux-android29", "-shared", "-s",
                    "-Wl,-z,max-page-size=16384", "-Wl,--gc-sections", "-Wl,--no-undefined",
                    "-Wl,-soname,"+output.name, "-Wl,--version-script="+str(exports),
                    *["-Wl,-u,"+s for s in symbols], "-Wl,--start-group",
                    *[str(libs/name) for name in hashes], "-Wl,--end-group", "-llog", "-lz",
                    "-ldl", "-landroid", "-o", str(linked)], check=True)
    output.write_bytes(linked.read_bytes())
    print(output, output.stat().st_size, hashlib.sha256(output.read_bytes()).hexdigest())
