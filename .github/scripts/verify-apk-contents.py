#!/usr/bin/env python3
"""Check that signed Mekka APKs contain the requested native architectures."""

import re
import sys
from pathlib import Path
from zipfile import BadZipFile, ZipFile

EXPECTED = {
    "arm64-v8a": {"arm64-v8a"},
    "universal": {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"},
}


def verify(tag, directory):
    if not re.fullmatch(r"r[1-9][0-9]*", tag):
        raise ValueError("Invalid release tag")
    if len(tag) > 11 or int(tag[1:]) > 2100000000:
        raise ValueError("Release tag is outside the supported Android version range")
    brand = "Mekuri" if int(tag[1:]) >= 3 else "Mekka"
    for variant, expected in EXPECTED.items():
        apk = Path(directory) / f"{brand}-{variant}-{tag}.apk"
        with ZipFile(apk) as archive:
            if "AndroidManifest.xml" not in archive.namelist():
                raise ValueError(f"{apk}: missing Android manifest")
            found = {name.split("/")[1] for name in archive.namelist() if name.startswith("lib/") and len(name.split("/")) >= 3 and name.endswith(".so")}
        if found != expected:
            raise ValueError(f"{apk}: expected {sorted(expected)}, found {sorted(found)}")
        print(f"{apk.name}: native ABIs verified: {', '.join(sorted(found))}")


if __name__ == "__main__":
    try:
        if len(sys.argv) != 3:
            raise ValueError("Usage: verify-apk-contents.py r<positive-number> <directory>")
        verify(sys.argv[1], sys.argv[2])
    except (OSError, BadZipFile, ValueError) as error:
        print(error, file=sys.stderr)
        sys.exit(1)
