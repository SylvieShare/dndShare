#!/usr/bin/env python3
"""Run the authenticated iOS sheet test on a disposable simulator and PostgreSQL."""

import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import platform
import subprocess
import tempfile
from uuid import UUID

from test import ROOT, postgres


def command(*args):
    return subprocess.check_output(args, text=True).strip()


def run(*args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def fixture_certificate(directory):
    extensions = directory / "extensions.cnf"
    extensions.write_text("""[req]
prompt = no
distinguished_name = root_name
[root_name]
CN = DnD Share simulator fixture CA
[ca]
basicConstraints = critical,CA:TRUE
keyUsage = critical,keyCertSign,cRLSign
[server]
basicConstraints = critical,CA:FALSE
keyUsage = critical,digitalSignature,keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName = IP:127.0.0.1
""", encoding="utf-8")
    root = directory / "ca.pem"
    root_key = directory / "ca.key"
    key = directory / "server.key"
    request = directory / "server.csr"
    cert = directory / "server.pem"
    run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-sha256", "-days", "1",
        "-config", extensions, "-extensions", "ca", "-keyout", root_key, "-out", root)
    run("openssl", "req", "-new", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=127.0.0.1",
        "-keyout", key, "-out", request)
    run("openssl", "x509", "-req", "-sha256", "-days", "1", "-in", request, "-CA", root,
        "-CAkey", root_key, "-CAcreateserial", "-extfile", extensions, "-extensions", "server", "-out", cert)
    return root, cert, key


@contextmanager
def simulator(root_certificate):
    simctl = ("xcrun", "simctl")
    devices = json.loads(command(*simctl, "list", "devices", "available", "--json"))["devices"]
    for runtime in sorted(devices, reverse=True):
        iphones = [device for device in devices[runtime] if device["name"].startswith("iPhone")]
        if ".iOS-" in runtime and iphones:
            template = iphones[0]
            break
    else:
        raise RuntimeError("An installed iPhone simulator runtime is required")
    device = command(*simctl, "create", "DnD Share isolated API", template["deviceTypeIdentifier"], runtime)
    UUID(device)
    try:
        run(*simctl, "boot", device)
        run(*simctl, "bootstatus", device, "-b")
        run(*simctl, "keychain", device, "add-root-cert", root_certificate)
        yield device
    finally:
        subprocess.run((*simctl, "shutdown", device), check=False)
        run(*simctl, "delete", device)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--derived-data", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    if platform.system() != "Darwin" or platform.machine() != "arm64":
        parser.error("The simulator test requires Xcode on Apple Silicon")
    derived = args.derived_data.resolve(strict=True)
    app = derived / "Build/Products/Debug-iphonesimulator/DndShare.app"
    debug_library = app / "DndShare.debug.dylib"
    product = debug_library if debug_library.is_file() else app / "DndShare"
    if b"https://127.0.0.1:18645" not in product.read_bytes():
        parser.error("Build DndShare for testing with the DND_IOS_FIXTURE Swift condition first")
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    if (output / "Sheet.xcresult").exists():
        parser.error("Use a new proof directory")
    env = dict(os.environ)
    env.pop("DNDSHARE_TEST_DSN", None)
    with tempfile.TemporaryDirectory(prefix="dndshare-ios-tls-") as temp, postgres(env) as database:
        root, cert, key = fixture_certificate(Path(temp))
        with simulator(root) as device:
            test_env = dict(database, DND_IOS_SIMULATOR=device, DND_IOS_DERIVED_DATA=str(derived),
                            DND_IOS_PROOF=str(output), DND_IOS_TLS_CERT=str(cert), DND_IOS_TLS_KEY=str(key))
            run("go", "test", "-count=1", "-v", "-run", "^TestIOSSheetPostgres$", "./internal/web",
                cwd=ROOT, env=test_env)


if __name__ == "__main__":
    main()
