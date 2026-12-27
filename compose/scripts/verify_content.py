"""Cross-check the actual APK, Wasm release and offline allowlist after a clean build."""
import hashlib
import json
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = "composeResources/ru.dndshare.resources/"


def files(folder):
    return {p.relative_to(folder).as_posix(): p for p in folder.rglob("*") if p.is_file()}


def same_paths(expected, actual, label):
    missing, extra = set(expected) - set(actual), set(actual) - set(expected)
    if missing or extra:
        raise ValueError(f"{label}: missing {sorted(missing)}, unexpected {sorted(extra)}")


def verify_worker(dist, source):
    worker = (dist / "worker.js").read_bytes()
    version, allowlist, script = worker.split(b"\n", 2)
    if source.read_bytes() != script:
        raise ValueError("Worker source mismatch")
    paths = sorted(path for path in files(dist) if path != "worker.js" and not path.endswith(".map"))
    if not allowlist.startswith(b"self.files = ") or json.loads(allowlist[13:]) != paths:
        raise ValueError("Incorrect offline allowlist")
    digest = hashlib.sha256(script)
    for path in paths:
        if path.startswith("api/"):
            raise ValueError("Private API data in offline assets")
        digest.update(path.encode())
        digest.update((dist / path).read_bytes())
    if version != f"self.version = '{digest.hexdigest()}'".encode():
        raise ValueError("Worker content version mismatch")
    return digest.hexdigest()


def verify(root):
    shared = root / "shared"
    dist = shared / "build/dist/wasmJs/productionExecutable"
    artwork = files(shared / "build/generated/dndArtwork")
    web = files(dist / ASSETS)
    same_paths(artwork, web, "Wasm resources")
    expected = {"files/" + p.name for p in (shared / "content/rules").glob("*.json")}
    if not expected:
        raise ValueError("Missing canonical rules")
    same_paths(expected, [name for name in artwork if name.startswith("files/") and name.count("/") == 1],
               "Packaged rules")
    prefix = "assets/" + ASSETS
    with zipfile.ZipFile(root / "androidApp/build/outputs/apk/preview/androidApp-preview.apk") as apk:
        entries = [p[len(prefix):] for p in apk.namelist() if p.startswith(prefix) and not p.endswith("/")]
        if len(entries) != len(set(entries)):
            raise ValueError("Duplicate APK resources")
        same_paths(artwork, entries, "APK resources")
        for path, source in artwork.items():
            raw = source.read_bytes()
            if web[path].read_bytes() != raw or apk.read(prefix + path) != raw:
                raise ValueError(f"Different content: {path}")
            if path in expected:
                canonical = (shared / "content/rules" / Path(path).name).read_bytes()
                if json.loads(raw) != json.loads(canonical):
                    raise ValueError(f"Unexpected rules: {path}")
    for name in ("basis_transcoder.js", "basis_transcoder.wasm"):
        if (dist / name).read_bytes() != (root / "texture/web" / name).read_bytes():
            raise ValueError(f"Unexpected decoder: {name}")
    for name in ("index.html", "dndshare.js", "sheet.wasm", "sheet-worker.js"):
        if not (dist / name).stat().st_size:
            raise ValueError(f"Empty web asset: {name}")
    return len(artwork), verify_worker(dist, root / "scripts/worker.js")


if __name__ == "__main__":
    count, version = verify(ROOT)
    print(f"Verified {count} shared resources in APK and Wasm, offline version {version}")
