import unittest

from verify_archive import verify_entitlements, verify_platform, verify_version


class ArchiveTest(unittest.TestCase):
    def test_device_version_matches_shared_preview(self):
        config = "MARKETING_VERSION = 0.2.374\nCURRENT_PROJECT_VERSION = 376\n"
        info = {"CFBundleShortVersionString": "0.2.374", "CFBundleVersion": "376"}
        verify_version(info, config)
        for key, old in [("CFBundleShortVersionString", "0.2.314"), ("CFBundleVersion", "316")]:
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, key):
                verify_version({**info, key: old}, config)

    def test_device_arm64(self):
        verify_platform("arm64\n", "Load command 12\n  platform IOS\n  minos 15.0\n")
        for arch, platform in [("arm64", "IOSSIMULATOR"), ("x86_64", "IOS"), ("arm64 x86_64", "IOS")]:
            with self.subTest(arch=arch, platform=platform), self.assertRaises(ValueError):
                verify_platform(arch, f"  platform {platform}\n")

    def test_signature_binds_bundle_and_domains(self):
        bundle = "ru.dndshare.preview"
        domains = ["applinks:dndshare.ru", "applinks:new.dndshare.ru"]
        key = "com.apple.developer.associated-domains"
        identity = "ABCDEFGHIJ." + bundle
        self.assertEqual(verify_entitlements({"application-identifier": identity, key: domains[::-1]}, bundle, domains), identity)
        for bad in [{}, {"application-identifier": "ABCDEFGHIJ.ru.other", key: domains},
                    {"application-identifier": identity, key: [domains[0]]}]:
            with self.assertRaises(ValueError):
                verify_entitlements(bad, bundle, domains)
