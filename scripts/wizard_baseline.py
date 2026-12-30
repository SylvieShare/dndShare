"""Reproduce the reviewed Vue wizard cases without installing or running Vue."""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import tempfile

ROOT = Path(__file__).resolve().parents[1]
ARCHIVE = ROOT / "compose/parity/wizard-v1.json.gz"
OUTPUT = ROOT / "compose/build/creation-parity/baseline.json"
# Pin the reviewed synthetic export before stripping presentation-only catalogue data.
SOURCE_SHA = "2ed05343890ed3cc008e40bc4c5d57082c9ff87737b52c7130558e8d7149cd6e"
DATA_SHA = "11d3ef3b140be9cbd886b76c24fda3f7bb1a2fc29a61c58558a5b415133cf33a"


def validate(matrix):
    editions = matrix["editions"]
    if [(e["version"], len(e["cases"])) for e in editions] != [("2014", 330), ("2024", 408)]:
        raise ValueError("Unexpected D&D matrix")
    red = matrix["redCases"]
    if len(red) != 30 or len({(row["role"], row["method"]) for row in red}) != 30:
        raise ValueError("Unexpected RED matrix")
    night = matrix["vampire"]["cases"]
    if len(night) != 2:
        raise ValueError("Unexpected V20 matrix")
    for group in [*(e["cases"] for e in editions), red, night]:
        if not all(row["vueDocument"]["values"] for row in group):
            raise ValueError("Empty wizard document")
    for rows in [*(e["items"] for e in editions), matrix["red"], *matrix["suggests"].values()]:
        if any(row.get("hidden") or row.get("deleted") or row.get("userId") for row in rows):
            raise ValueError("Non-public catalogue entry")


def project(source):
    raw = source.read_bytes()
    if hashlib.sha256(raw).hexdigest() != SOURCE_SHA:
        raise ValueError("Expected the reviewed public export")
    matrix = json.loads(raw)
    validate(matrix)
    # Do not transform vueDocument, choices, expected answers or advancement vectors.
    for rows in [*(e["items"] for e in matrix["editions"]), matrix["red"]]:
        for row in rows:
            for field in ("changedAt", "createdAt", "automationNote", "svg", "iconImageUrl", "coverImageUrl"):
                row.pop(field, None)
            for field in ("description", "desc", "import_fingerprint"):
                row.get("data", {}).pop(field, None)
    for rows in matrix["suggests"].values():
        for row in rows:
            for field in ("desc", "svg", "iconImageUrl"):
                row.pop(field, None)
    return json.dumps(matrix, ensure_ascii=False, separators=(",", ":")).encode()


def restore(archive=ARCHIVE, destination=OUTPUT):
    with gzip.open(archive, "rb") as stream:
        raw = stream.read(18_000_001)
    if len(raw) > 18_000_000 or hashlib.sha256(raw).hexdigest() != DATA_SHA:
        raise ValueError("Unexpected wizard baseline")
    validate(json.loads(raw))
    destination.parent.mkdir(parents=True, exist_ok=True)
    if destination.is_file() and destination.read_bytes() == raw:
        return destination
    with tempfile.TemporaryDirectory(dir=destination.parent) as temp:
        staging = Path(temp) / "baseline.json"
        staging.write_bytes(raw)
        staging.replace(destination)
    return destination


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pack", type=Path, help="rebuild missing archive from the exact reviewed matrix")
    args = parser.parse_args()
    if args.pack:
        payload = project(args.pack)
        if hashlib.sha256(payload).hexdigest() != DATA_SHA:
            raise ValueError("Unexpected projection")
        with ARCHIVE.open("xb") as target:
            target.write(gzip.compress(payload, compresslevel=9, mtime=0))
    print(restore())
