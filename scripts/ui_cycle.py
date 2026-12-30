"""Targeted Compose checks and private, timestamped visual reviews."""
import argparse
from datetime import datetime
import hashlib
from html import escape
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

from toolchain import project_environment

ROOT = Path(__file__).resolve().parents[1]
COMPOSE = ROOT / "compose"
FRONTEND = ROOT / "frontend"
VUE = COMPOSE / "build/vue-review"
HISTORY = COMPOSE / "build/ui-history"
ENV = project_environment(ROOT)
NODE = shutil.which("node", path=ENV["PATH"])
GRADLE = COMPOSE / ("gradlew.bat" if os.name == "nt" else "gradlew")


def run(*args, cwd=COMPOSE):
    print(">", *args, flush=True)
    subprocess.run(args, cwd=cwd, env=ENV, check=True)


def vue_bundle():
    # Ignore output and dependencies. Include untracked input files and local edits.
    files = subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard", "--",
         "frontend", "design", ".node-version"], cwd=ROOT,
    ).split(b"\0")
    digest = hashlib.sha256()
    for name in sorted(filter(None, files)):
        file = ROOT / os.fsdecode(name)
        if file.is_file():
            digest.update(name + b"\0")
            digest.update(hashlib.sha256(file.read_bytes()).digest())
    stamp = VUE / ".inputs"
    if (VUE / "index.html").exists() and stamp.exists() and stamp.read_text() == digest.hexdigest():
        return
    run(NODE, "node_modules/vite/bin/vite.js", "build", "--outDir", VUE, "--emptyOutDir", cwd=FRONTEND)
    stamp.write_text(digest.hexdigest())


def revision(directory):
    return subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=directory, text=True).strip()


def history_index():
    rows = []
    for record in sorted(HISTORY.glob("*/run.json"), reverse=True):
        info = json.loads(record.read_text(encoding="utf8"))
        folder = record.parent
        links = [f'<a href="{folder.name}/{file.name}">{label}</a>'
                 for pattern, label in [("review.html", "Сравнение"), ("*.apk", "APK"),
                                        ("differences.json", "Разница RGB"), ("run.json", "Параметры")]
                 for file in folder.glob(pattern)]
        what = " · ".join([info["profile"], info["commit"][:8], info["status"], str(info["seconds"]) + " с"])
        rows.append(f"<li>{folder.name} · {escape(what)}<br>" + " · ".join(links) + "</li>")
    document = """<!doctype html><html lang="ru"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1"><title>История UI</title>
<style>body{font:16px/1.6 system-ui;color:#eee;background:#19191d;max-width:860px;margin:4vw auto;padding:16px}
li{padding:14px 0;border-bottom:1px solid #444}a{color:#c6b8ff}</style>
<h1>Проверки интерфейса</h1><ul>""" + "".join(rows) + "</ul></html>"
    (HISTORY / "index.html").write_text(document, encoding="utf8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", choices=["quick", "device", "release", "catalog", "watch"])
    parser.add_argument("--cases", default="sheet,attacks")
    parser.add_argument("--sizes", default="phone")
    parser.add_argument("--smoke", choices=["weapons", "metrics", "stats", "rolls", "reroll", "sheet-motion", "spells"], default="weapons")
    parser.add_argument("--vue-dist", type=Path, help="Use a previously built Vue reference instead of its source tree")
    options = parser.parse_args()
    if options.vue_dist is not None:
        options.vue_dist = str(options.vue_dist.resolve())
        if not (Path(options.vue_dist) / "index.html").is_file():
            parser.error("--vue-dist must contain index.html")
    if options.profile == "watch":
        run(GRADLE, ":shared:uiDev", "--continuous", "--build-cache")
        return
    start = time.monotonic()
    out = HISTORY / datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    out.mkdir(parents=True)
    meta = dict(vars(options), commit=revision(ROOT), library=revision(COMPOSE / "vendor/android-share-ui"),
                dirty=bool(subprocess.check_output(["git", "status", "--porcelain"], cwd=ROOT)), status="failed")
    try:
        # Both Webpack variants share Kotlin's staging directory.
        tasks = [] if options.profile == "release" else [":shared:uiDev"]
        if options.profile == "catalog":
            tasks = [":catalog:assembleDebug", ":share-ui:testAndroidHostTest"]
        if options.profile in ("device", "release"):
            tasks += [":androidApp:verifyPreviewResources", ":shared:testAndroidHostTest"]
        if options.profile == "release":
            tasks += [":rules:jvmTest", ":data:jvmTest", ":share-ui:testAndroidHostTest",
                      ":androidApp:lintPreview", ":shared:compileKotlinIosArm64", ":shared:wasmJsBrowserDistribution"]
        run(GRADLE, *tasks, "--build-cache", "--console=plain")
        if options.profile in ("device", "release", "catalog"):
            apk = ("catalog/build/outputs/apk/debug/catalog-debug.apk" if options.profile == "catalog"
                   else "androidApp/build/outputs/apk/preview/androidApp-preview.apk")
            target = Path(shutil.copy2(COMPOSE / apk, out))
            meta["apkSha256"] = hashlib.sha256(target.read_bytes()).hexdigest()
        if options.profile != "catalog":
            production = options.profile == "release"
            if production:
                run(sys.executable, "-B", "scripts/verify_content.py")
            run(NODE, "scripts/smoke.mjs", "--signed-in", "--" + options.smoke, *([] if production else ["--dev"]))
            if not options.vue_dist:
                run(NODE, "parity/check.mjs", "--compare-vue")
                vue_bundle()
            dist = "shared/build/dist/wasmJs/productionExecutable" if production else "build/ui-dev"
            run(NODE, "scripts/visual-review.mjs", options.vue_dist or VUE, "--compose=" + dist, "--cases=" + options.cases,
                "--sizes=" + options.sizes, "--out=" + str(out))
            meta["warnings"] = sum(bool(row["warnings"]) for row in json.loads((out / "results.json").read_text(encoding="utf8")))
        meta["status"] = "passed"
    finally:
        meta["seconds"] = round(time.monotonic() - start, 1)
        (out / "run.json").write_text(json.dumps(meta, indent=2), encoding="utf8")
        history_index()
        print(out, meta["status"], meta["seconds"], flush=True)


if __name__ == "__main__":
    main()
