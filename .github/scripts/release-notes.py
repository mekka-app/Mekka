#!/usr/bin/env python3
"""Create release notes from the Mekka changelog and previous Mekka tag."""

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REPO = "https://github.com/mekka-app/Mekka"


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT, text=True).strip()


def notes(tag):
    match = re.fullmatch(r"r([1-9][0-9]*)", tag)
    if not match or int(match.group(1)) > 2100000000:
        raise ValueError("Release tag must be r followed by a positive Android version code")
    changelog = (ROOT / "CHANGELOG.md").read_text(encoding="utf-8")
    section = re.search(rf"(?ms)^## \[{re.escape(tag)}\][^\n]*\n(.*?)(?=^## \[|\Z)", changelog)
    if not section or not section.group(1).strip():
        raise ValueError(f"Add a non-empty ## [{tag}] section to CHANGELOG.md first")
    versions = []
    for candidate in git("tag", "--list", "r*").splitlines():
        m = re.fullmatch(r"r([1-9][0-9]*)", candidate)
        if m:
            if int(m.group(1)) >= int(match.group(1)):
                raise ValueError(f"Release tag must be newer than existing tag {candidate}")
            ancestor = subprocess.run(["git", "merge-base", "--is-ancestor", candidate, "HEAD"], cwd=ROOT)
            if ancestor.returncode == 0:
                versions.append((int(m.group(1)), candidate))
    body = f"#### What's Changed\n\n{section.group(1).strip()}\n"
    if versions:
        previous = max(versions)[1]
        body += f"\n**Full Changelog**: [{previous}...{tag}]({REPO}/compare/{previous}...{tag})\n"
    else:
        body += f"\nBased on [Komikku]({REPO.replace('mekka-app/Mekka', 'komikku-app/komikku')}).\n"
    body += "\n> [!TIP]\n> Unsure which APK to download? Choose the universal APK.\n"
    return body


if __name__ == "__main__":
    try:
        if len(sys.argv) != 2:
            raise ValueError("Usage: release-notes.py r<positive-number>")
        print(notes(sys.argv[1]), end="")
    except (ValueError, subprocess.CalledProcessError) as error:
        print(error, file=sys.stderr)
        sys.exit(1)
