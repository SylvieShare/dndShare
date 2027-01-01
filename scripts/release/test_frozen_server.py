import base64
import hashlib
import json
import runpy
import unittest
from copy import deepcopy
from pathlib import Path
from unittest.mock import Mock


rehearsal = runpy.run_path(str(Path(__file__).with_name("test-frozen-server.py")))
check_release_pair = rehearsal["check_release_pair"]
check_update_package = rehearsal["check_update_package"]


def release(build=267):
    return {
        "frontend": {"build": build, "sourceHash": str(build), "nativeRuntime": "android",
                     "apiContract": 1, "dataContract": 1},
        "android": {"build": 12},
        "publicKey": "release-key",
    }


class FrozenServerChecks(unittest.TestCase):
    def test_only_explicit_frontend_update_accepts_a_new_package(self):
        old, new = release(), release(268)
        check_release_pair(old, deepcopy(old))
        check_release_pair(old, new, frontend_update=True)
        for previous, candidate, allow in [(old, new, False), (new, old, True), (old, old, True)]:
            with self.assertRaises(RuntimeError):
                check_release_pair(previous, candidate, frontend_update=allow)

    def test_frontend_update_cannot_change_android_compatibility(self):
        for key in ("apiContract", "dataContract", "nativeRuntime", "android", "publicKey"):
            with self.subTest(key=key):
                old, new = release(), release(268)
                record = new if key in new else new["frontend"]
                record[key] = "changed"
                with self.assertRaises(RuntimeError):
                    check_release_pair(old, new, frontend_update=True)

    def test_download_must_match_metadata_size_and_digest(self):
        info = release()
        archive = b"fixture package"
        bundle_hash = hashlib.sha256(archive).hexdigest()
        info["frozenBundle"] = bundle_hash + ".zip"
        payload = dict(info["frontend"], format=1, applicationId="ru.dndshare.client",
                       bundleBytes=len(archive), bundleSha256=bundle_hash)

        def envelope(manifest):
            return json.dumps({"payload": base64.b64encode(json.dumps(manifest).encode()).decode()})

        site = Mock()
        site.request.return_value = (archive, {})
        check_update_package(site, info, envelope(payload))
        site.request.assert_called_once_with("/api/frontend-updates/" + info["frozenBundle"])
        for change in ({"build": 1}, {"bundleBytes": 1}, {"bundleSha256": "../latest.json"}):
            with self.subTest(change=change), self.assertRaises(RuntimeError):
                check_update_package(site, info, envelope(payload | change))
        site.request.return_value = (b"x" * len(archive), {})
        with self.assertRaises(RuntimeError):
            check_update_package(site, info, envelope(payload))


if __name__ == "__main__":
    unittest.main()
