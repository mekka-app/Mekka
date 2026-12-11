"""Regression checks for Mekka's fork identity and safe build defaults."""

import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class ForkConfigurationTest(unittest.TestCase):
    def text(self, path):
        return (ROOT / path).read_text(encoding="utf-8")

    def test_application_and_benchmark_package(self):
        self.assertIn('applicationId = "app.mekka"', self.text("app/build.gradle.kts"))
        for name in ("StartupBenchmark.kt", "BaselineProfileGenerator.kt"):
            source = self.text(f"macrobenchmark/src/main/java/tachiyomi/macrobenchmark/{name}")
            self.assertIn('packageName = "app.mekka.benchmark"', source)

    def test_app_label(self):
        root = ET.parse(ROOT / "app/src/main/res/values/strings.xml").getroot()
        self.assertEqual(root.find("string[@name='app_name']").text, "Mekka")

    def test_launcher_variants_use_mekka_mark(self):
        ns = {"android": "http://schemas.android.com/apk/res/android"}
        foregrounds = []
        for variant in ("main", "debug", "beta"):
            path = ROOT / f"app/src/{variant}/res/drawable/ic_launcher_foreground.xml"
            root = ET.parse(path).getroot()
            foregrounds.append(root.find("path").get(f"{{{ns['android']}}}pathData"))
        self.assertEqual(len(set(foregrounds)), 1)
        self.assertTrue(foregrounds[0].startswith("M29,76"))

    def test_about_screen_and_in_app_icons_use_mekka(self):
        source = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/about/AboutScreen.kt")
        self.assertIn("https://github.com/mekka-app/Mekka", source)
        self.assertNotIn("https://komikku-app.github.io/privacy/", source)
        ns = "{http://schemas.android.com/apk/res/android}"
        for name in ("ic_komikku.xml", "ic_komikku_dark.xml"):
            root = ET.parse(ROOT / f"app/src/main/res/drawable/{name}").getroot()
            self.assertTrue(root.find("path").get(f"{ns}pathData").startswith("M29,76"))

    def test_updater_targets_mekka_not_upstream(self):
        source = self.text("app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt")
        self.assertNotIn('"komikku-app/komikku', source)
        self.assertIn('"mekka-app/Mekka"', source)
        config = self.text("gradle/build-logic/src/main/kotlin/mihon/gradle/BuildConfig.kt")
        self.assertIn('enableUpdater: Boolean = project.hasProperty("enable-updater")', config)
        self.assertIn('includeTelemetry: Boolean = project.hasProperty("include-telemetry")', config)

    def test_only_mekka_workflow_is_active_and_has_safe_defaults(self):
        active = ROOT / ".github/workflows"
        self.assertEqual(
            sorted(p.name for p in active.glob("*.yml")),
            ["mekka-ci.yml", "mekka-emulator-smoke.yml", "mekka-release.yml"],
        )
        workflow = self.text(".github/workflows/mekka-ci.yml")
        self.assertNotIn("-Pinclude-telemetry", workflow)
        self.assertNotIn("-Penable-updater", workflow)
        self.assertNotIn("secrets.", workflow)
        self.assertNotIn("sign-android-release", workflow)
        self.assertIn("./gradlew assembleDebug", workflow)
        emulator = self.text(".github/workflows/mekka-emulator-smoke.yml")
        self.assertNotIn("secrets.", emulator)
        self.assertNotIn("-Pinclude-telemetry", emulator)
        self.assertNotIn("-Penable-updater", emulator)


if __name__ == "__main__":
    unittest.main()
