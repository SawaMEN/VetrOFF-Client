#!/usr/bin/env python3
"""Report actual APK ZIP sizes without unpacking binaries."""
import json
import pathlib
import sys
import zipfile

apk = pathlib.Path(sys.argv[1])
with zipfile.ZipFile(apk) as archive:
    entries = [
        {"path": item.filename, "bytes": item.file_size,
         "compressed_bytes": item.compress_size}
        for item in archive.infolist() if not item.is_dir()
    ]
native = [item for item in entries if item["path"].startswith("lib/") and item["path"].endswith(".so")]
print(json.dumps({
    "apk_bytes": apk.stat().st_size,
    "native_bytes": sum(item["bytes"] for item in native),
    "native_compressed_bytes": sum(item["compressed_bytes"] for item in native),
    "native_components": sorted(native, key=lambda item: item["bytes"], reverse=True),
    "dex_bytes": sum(item["bytes"] for item in entries if item["path"].endswith(".dex")),
}, indent=2))
