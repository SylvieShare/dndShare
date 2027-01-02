#!/usr/bin/env python3
"""Verify a device archive or exported iOS application."""

import argparse
import json
from pathlib import Path
import plistlib
import re
import subprocess


IOS = Path(__file__).resolve().parent
FIXTURE_ORIGIN = b"https://127.0.0.1:18645"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def setting(config, name):
    match = re.search(rf"^{re.escape(name)}[ \t]*=[ \t]*(\S+)[ \t]*$", config, re.MULTILINE)
    if not match:
        raise ValueError(f"Missing build setting {name}")
    return match.group(1)


def verify_version(info, config):
    for key, setting_name in [
        ("CFBundleShortVersionString", "MARKETING_VERSION"),
        ("CFBundleVersion", "CURRENT_PROJECT_VERSION"),
    ]:
        expected = setting(config, setting_name)
        actual = info.get(key)
        require(actual == expected, f"Unexpected {key}: {actual!r}, expected {expected!r}")


def verify_platform(architectures, build):
    require(architectures.split() == ["arm64"], "Expected an arm64 device executable")
    platforms = set(re.findall(r"^\s*platform\s+(\S+)$", build, re.MULTILINE))
    require(platforms in ({"IOS"}, {"2"}), "Expected an iOS device Mach-O platform")


def verify_entitlements(entitlements, bundle, domains):
    app_id = entitlements.get("application-identifier")
    require(isinstance(app_id, str) and re.fullmatch(r"[A-Z0-9]{10}\." + re.escape(bundle), app_id),
            "The signature must carry the application identifier for this bundle")
    require(sorted(entitlements.get("com.apple.developer.associated-domains", [])) == sorted(domains),
            "Associated domains in the signature differ from the project")
    return app_id


def verify(path, unsigned=False):
    app = path / "Products" / "Applications" / "DndShare.app" if path.suffix == ".xcarchive" else path
    require(app.suffix == ".app" and app.is_dir(), "Provide a DndShare.xcarchive or a DndShare.app")
    config = (IOS / "DndShare.xcconfig").read_text(encoding="utf-8")
    bundle = setting(config, "PRODUCT_BUNDLE_IDENTIFIER")
    with (app / "Info.plist").open("rb") as source:
        info = plistlib.load(source)
    verify_version(info, (IOS.parent / "preview-version.xcconfig").read_text(encoding="utf-8"))
    require(info.get("CFBundleIdentifier") == bundle, "Unexpected iOS bundle identifier")
    require(info.get("CFBundleSupportedPlatforms") == ["iPhoneOS"], "Expected an iPhoneOS application")
    executable = info.get("CFBundleExecutable", "")
    require(executable == "DndShare", "Unexpected iOS executable name")
    binary = app / executable
    verify_platform(subprocess.check_output(["xcrun", "lipo", "-archs", binary], text=True),
                    subprocess.check_output(["xcrun", "vtool", "-show-build", binary], text=True))
    require(FIXTURE_ORIGIN not in binary.read_bytes(), "The device archive includes the simulator API fixture")
    report = {
        "bundleIdentifier": bundle,
        "version": info["CFBundleShortVersionString"],
        "build": info["CFBundleVersion"],
        "minimumOS": info["MinimumOSVersion"],
        "platform": "iPhoneOS",
        "architecture": "arm64",
        "signing": "unchecked" if unsigned else "verified",
    }
    if not unsigned:
        subprocess.run(["codesign", "--verify", "--deep", "--strict", app], check=True)
        raw = subprocess.check_output(["codesign", "--display", "--entitlements", "-", app])
        with (IOS / "DndShare" / "DndShare.entitlements").open("rb") as source:
            domains = plistlib.load(source)["com.apple.developer.associated-domains"]
        report["applicationIdentifier"] = verify_entitlements(plistlib.loads(raw), bundle, domains)
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--unsigned", action="store_true", help="verify the device binary without requiring a distribution signature")
    args = parser.parse_args()
    try:
        report = verify(args.archive.resolve(strict=True), unsigned=args.unsigned)
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.exit(1, f"{error}\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
