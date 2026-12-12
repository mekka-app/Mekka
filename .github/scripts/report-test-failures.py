#!/usr/bin/env python3
"""Expose failed JUnit test names and messages in CI check annotations."""

import xml.etree.ElementTree as ET
from pathlib import Path


def escape(text):
    return text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")


for path in Path(".").glob("**/build/test-results/**/TEST-*.xml"):
    try:
        root = ET.parse(path).getroot()
    except (OSError, ET.ParseError):
        continue
    for case in root.iter("testcase"):
        for failure in case.findall("failure") + case.findall("error"):
            name = f"{case.get('classname', '')} > {case.get('name', '')}"
            details = failure.get("message") or failure.text or "Test failed"
            print(f"::error::{escape(name)}: {escape(details[:4000])}")
