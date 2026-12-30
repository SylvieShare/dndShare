"""Checks the pinned offline reference, not the current catalogue or live accounts."""
import gzip
import json
from pathlib import Path
import tempfile
import unittest

import wizard_baseline as baseline


class WizardBaselineTest(unittest.TestCase):
    def test_recover_stale_output_without_touching_a_local_export(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "baseline.json"
            custom = path.with_name("matrix.json")
            custom.write_bytes(b"custom")
            path.write_bytes(b"incomplete")
            data = json.loads(baseline.restore(destination=path).read_bytes())
            self.assertEqual(data["loadedAt"], "2026-12-27T15:26:11.811Z")
            self.assertEqual([len(e["advancement"]) for e in data["editions"]], [1763, 1920])
            self.assertEqual([len(e["featCases"]) for e in data["editions"]], [85, 342])
            self.assertEqual([len(e["possessions"]) for e in data["editions"]], [79, 69])
            self.assertEqual(custom.read_bytes(), b"custom")
            before = path.stat().st_mtime_ns
            baseline.restore(destination=path)
            self.assertEqual(path.stat().st_mtime_ns, before)

    def test_reject_modified_input_before_replacing_previous_output(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "baseline.json"
            path.write_bytes(b"previous")
            archive = path.with_suffix(".gz")
            archive.write_bytes(gzip.compress(b"{}"))
            with self.assertRaisesRegex(ValueError, "Unexpected wizard baseline"):
                baseline.restore(archive, path)
            self.assertEqual(path.read_bytes(), b"previous")
            with self.assertRaisesRegex(ValueError, "reviewed public export"):
                baseline.project(path)

    def test_missing_documents_duplicate_roles_and_private_rows_are_rejected(self):
        data = json.loads(gzip.decompress(baseline.ARCHIVE.read_bytes()))
        for rows, key, wrong in [
            (data["editions"][0]["cases"][0]["vueDocument"], "values", {}),
            (data["redCases"], 0, data["redCases"][1]),
            (data["red"][0], "hidden", True),
        ]:
            before = rows[key]
            rows[key] = wrong
            with self.assertRaises(ValueError):
                baseline.validate(data)
            rows[key] = before


if __name__ == "__main__":
    unittest.main()
