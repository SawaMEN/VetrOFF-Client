#!/usr/bin/env python3
"""Download the pinned official Android assets and check their SHA-256."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
from pathlib import Path
import tempfile
from urllib.request import urlopen


ROOT = Path(__file__).resolve().parents[1]


def verify(asset, path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest() == asset["sha256"]


def fetch(asset, destination):
    final = destination / asset["asset"]
    if final.exists() and verify(asset, final):
        print(f"Verified {final.name}", flush=True)
        return
    with tempfile.NamedTemporaryFile(dir=destination, delete=False) as tmp:
        partial = Path(tmp.name)
        try:
            with tmp, urlopen(asset["url"], timeout=90) as response:
                while data := response.read(1024 * 1024):
                    tmp.write(data)
            if not verify(asset, partial):
                raise ValueError(f"SHA-256 mismatch for {final.name}")
            partial.replace(final)
        finally:
            partial.unlink(missing_ok=True)
    print(f"Verified {final.name}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--all", action="store_true", help="Also verify assets reserved for future integrations")
    args = parser.parse_args()
    args.destination.mkdir(parents=True, exist_ok=True)
    locked = json.loads((ROOT / "cores.lock.json").read_text())
    assets = [entry for name, entry in locked.items() if name != "VetroffProxy"] if args.all else []
    with ThreadPoolExecutor() as pool:
        list(pool.map(lambda asset: fetch(asset, args.destination), assets))


if __name__ == "__main__":
    main()
