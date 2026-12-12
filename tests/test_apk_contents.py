"""Tests for APK architecture verification using small synthetic ZIPs."""

import importlib.util
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/verify-apk-contents.py"
spec = importlib.util.spec_from_file_location("mekka_verify_apk", SCRIPT)
checker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checker)


def create(path, abis, manifest=True):
    with ZipFile(path, "w") as apk:
        if manifest:
            apk.writestr("AndroidManifest.xml", b"manifest")
        for abi in abis:
            apk.writestr(f"lib/{abi}/libtest.so", b"test")


class ApkContentsTest(unittest.TestCase):
    def test_expected_abis_pass(self):
        with tempfile.TemporaryDirectory() as directory:
            for variant, abis in checker.EXPECTED.items():
                create(Path(directory) / f"Mekka-{variant}-r1.apk", abis)
            checker.verify("r1", directory)

    def test_r3_uses_mekuri_asset_names(self):
        with tempfile.TemporaryDirectory() as directory:
            for variant, abis in checker.EXPECTED.items():
                create(Path(directory) / f"Mekuri-{variant}-r3.apk", abis)
            checker.verify("r3", directory)

    def test_oversized_tag_is_rejected(self):
        with self.assertRaises(ValueError):
            checker.verify("r2100000001", "/tmp")

    def test_wrong_abi_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            create(Path(directory) / "Mekka-arm64-v8a-r1.apk", {"x86"})
            with self.assertRaisesRegex(ValueError, "expected"):
                checker.verify("r1", directory)

    def test_missing_manifest_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            create(Path(directory) / "Mekka-arm64-v8a-r1.apk", {"arm64-v8a"}, manifest=False)
            with self.assertRaisesRegex(ValueError, "manifest"):
                checker.verify("r1", directory)

    def test_invalid_tag_fails(self):
        with self.assertRaises(ValueError):
            checker.verify("r../bad", "/tmp")


if __name__ == "__main__":
    unittest.main()
