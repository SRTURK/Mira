"""Import only the three offline MomentBridge runtime assets."""
import hashlib
from pathlib import Path
import sys
from zipfile import ZipFile

dest = Path(__file__).resolve().parents[1] / 'app/src/main'
source = Path(sys.argv[1])
files = {
    'assets/codec.bin': 'b904767da6cf0a5a2449d2f314c96b731a8e6d5f30b16b2c8bd9c3efbbb2152e',
    'assets/profile.bin': '99ebeefd3ff168fcd3efa12baa121d80d252d527349db27980b42b10c77b9c8c',
    'lib/arm64-v8a/libmbraw.so': '9ac18a2cf382a5bc820247127a55666e0c689d7c6af4f869fc27172cf0d0d63e',
}
with ZipFile(source/'dist/MomentBridge-Android.apk') as apk:
    data = {name: apk.read(name) for name in files}
for name, content in data.items():
    if hashlib.sha256(content).hexdigest() != files[name]:
        raise ValueError('Unexpected MomentBridge asset ' + name)
for name, content in data.items():
    path = dest/name.replace('lib/', 'jniLibs/', 1)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(content)
