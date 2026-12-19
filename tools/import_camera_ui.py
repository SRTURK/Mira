"""Import local camera assets for the Xiaomi 17 Ultra development build."""
from pathlib import Path
import sys,zipfile
assets=Path(__file__).resolve().parents[1]/'app/src/main/assets'
assets.mkdir(parents=True,exist_ok=True)
with zipfile.ZipFile(sys.argv[1]) as package:
    for name,dst in [('res/OCR.ttf','digits.ttf'),('res/z5h.ttf','medium.ttf'),('res/epf.webp','card.webp')]:
        (assets/dst).write_bytes(package.read(name))
