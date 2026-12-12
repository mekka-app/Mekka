"""Ensure the unfinished isolation experiment stays debug-only and non-exported."""

import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"
SERVICE = "app.mekuri.isolation.IsolationProbeService"


class IsolationProbeConfigurationTest(unittest.TestCase):
    def test_probe_is_isolated_and_not_exported_in_debug_only(self):
        debug = ET.parse(ROOT / "app/src/debug/AndroidManifest.xml").getroot()
        probes = [s for s in debug.findall("application/service") if s.get(ANDROID + "name") == SERVICE]
        self.assertEqual(len(probes), 1)
        self.assertEqual(probes[0].get(ANDROID + "exported"), "false")
        self.assertEqual(probes[0].get(ANDROID + "isolatedProcess"), "true")
        self.assertEqual(probes[0].get(ANDROID + "process"), ":isolation_probe")
        main = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
        self.assertFalse(any(s.get(ANDROID + "name") == SERVICE for s in main.findall("application/service")))
        for name in ("IIsolationProbe.aidl", "INetworkProbe.aidl"):
            self.assertFalse((ROOT / "app/src/main/aidl/app/mekuri/isolation" / name).exists())
            self.assertTrue((ROOT / "app/src/debug/aidl/app/mekuri/isolation" / name).exists())

    def test_sandbox_service_is_isolated_and_not_exported(self):
        main = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
        services = [s for s in main.findall("application/service") if s.get(ANDROID + "name") == "app.mekuri.sandbox.ExtensionProcessService"]
        self.assertEqual(len(services), 1)
        self.assertEqual(services[0].get(ANDROID + "exported"), "false")
        self.assertEqual(services[0].get(ANDROID + "isolatedProcess"), "true")
        self.assertEqual(services[0].get(ANDROID + "process"), ":sandbox_extension")

    def test_host_bootstrap_skip_is_debug_and_process_specific(self):
        app = (ROOT / "app/src/main/java/eu/kanade/tachiyomi/App.kt").read_text()
        self.assertIn("BuildConfig.DEBUG && isIsolationProbeProcess()", app)
        self.assertIn(':isolation_probe"', app)
        self.assertIn('if (isSandboxExtensionProcess()) return', app)


if __name__ == "__main__":
    unittest.main()
