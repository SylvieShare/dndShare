import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from verify_content import same_paths, verify_worker


class DistributionTests(unittest.TestCase):
    def test_test_data_and_omissions_are_rejected(self):
        for names in (["red.json", "played-solo.json"], []):
            with self.assertRaises(ValueError):
                same_paths(["red.json"], names, "rules")

    def test_worker_must_match_real_files_and_content(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            dist = root / "dist"
            dist.mkdir()
            source = root / "source.js"
            source.write_bytes(b"// source")
            asset = dist / "sheet.wasm"
            asset.write_bytes(b"demo")
            version = hashlib.sha256(b"// sourcesheet.wasmdemo").hexdigest()
            header = f"self.version = '{version}'\nself.files = {json.dumps([asset.name])}\n"
            (dist / "worker.js").write_bytes(header.encode() + source.read_bytes())
            self.assertEqual(version, verify_worker(dist, source))
            asset.write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "version"):
                verify_worker(dist, source)
            (dist / "extra.js").touch()
            with self.assertRaisesRegex(ValueError, "allowlist"):
                verify_worker(dist, source)


if __name__ == "__main__":
    unittest.main()
