#!/usr/bin/env python3
"""Run project tests with explicit profiles and disposable local PostgreSQL."""
import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
from toolchain import project_environment

ROOT = Path(__file__).resolve().parents[1]


def run(command, cwd=ROOT, env=None):
    print("\n> " + " ".join(map(str, command)), flush=True)
    subprocess.run(list(map(str, command)), cwd=cwd, env=project_environment(ROOT, env), check=True)


def free_port():
    with socket.socket() as listener:
        listener.bind(("127.0.0.1", 0))
        return listener.getsockname()[1]


@contextmanager
def postgres(env):
    if env.get("DNDSHARE_TEST_DSN"):
        yield dict(env, DNDSHARE_TEST_REQUIRED="1")
        return
    for tool in ["initdb", "pg_ctl", "createdb"]:
        if not shutil.which(tool):
            raise RuntimeError("Install local PostgreSQL or set DNDSHARE_TEST_DSN to a 127.0.0.1/dndshare_test_* parent database")
    with tempfile.TemporaryDirectory(prefix="dndshare-test-") as directory:
        data = Path(directory) / "data"
        port = free_port()
        run(["initdb", "-D", data, "-A", "trust", "-U", "dndshare_test", "--no-locale", "--encoding=UTF8"], env=env)
        started = False
        try:
            run(["pg_ctl", "-D", data, "-l", Path(directory) / "postgres.log", "-o", f"-p {port} -h 127.0.0.1 -k {directory}", "-w", "start"], env=env)
            started = True
            run(["createdb", "-h", "127.0.0.1", "-p", port, "-U", "dndshare_test", "dndshare_test_runner"], env=env)
            yield dict(env, DNDSHARE_TEST_REQUIRED="1", DNDSHARE_TEST_DSN=f"postgres://dndshare_test@127.0.0.1:{port}/dndshare_test_runner?sslmode=disable")
        finally:
            if started:
                run(["pg_ctl", "-D", data, "-m", "fast", "-w", "stop"], env=env)


def backend(env, database):
    # These inputs belong to the explicit compose-db, vue-db and stock-db profiles.
    # An inherited site must not start a browser under Go's ordinary test timeout.
    env = env.copy()
    for name in ("DND_COMPOSE_RELEASE", "DND_COMPOSE_UI_DEV", "DND_VUE_MATRIX", "DNDSHARE_STOCK_MATRIX"):
        env.pop(name, None)
    if database:
        with postgres(env) as pg_env:
            run(["go", "test", "-count=1", "./..."], env=pg_env)
    else:
        run(["go", "test", "./..."], env=env)
    run(["go", "vet", "./..."], env=env)
    run(["go", "build", "./..."], env=env)


def scripts(env):
    node_tests = sorted((ROOT / "scripts").rglob("*.test.mjs"))
    run(["node", "--test", *node_tests], env=env)
    for directory in ["deploy", "scripts/docs", "scripts/design", "scripts/dev", "scripts/visual", "scripts/creatures", "scripts/rules-editions", "scripts/spell-automation", "scripts/spell-automation/review"]:
        run([sys.executable, "-m", "unittest", "discover", "-s", directory, "-p", "test_*.py"], env=env)


def frontend(env, build):
    run(["npm", "test"], cwd=ROOT / "frontend", env=env)
    if build:
        run(["npm", "run", "build"], cwd=ROOT / "frontend", env=env)


def browser(env, project=None):
    env = dict(env, DNDSHARE_BROWSER_DEV_PORT=str(free_port()), DNDSHARE_BROWSER_BUILD_PORT=str(free_port()))
    report_name = project or "browser"
    env.setdefault("DNDSHARE_BROWSER_REPORT", str(ROOT / "frontend/target/test-reports" / (report_name + ".json")))
    env.setdefault("DNDSHARE_BROWSER_OUTPUT", str(ROOT / "frontend/target/test-results" / report_name))
    command = ["npm", "run", "test:browser", "--"]
    if project:
        env["DNDSHARE_TEST_MODELS"] = "1"
        command = ["npx", "playwright", "test", "-c", "playwright.suite.config.js", "--project", project]
    failure = None
    try:
        run(command, cwd=ROOT / "frontend", env=env)
    except subprocess.CalledProcessError as error:
        failure = error
    if not project:
        with postgres(env) as pg_env:
            run(["go", "test", "-count=1", "-run", "^TestBrowserAuthPostgres$", "./internal/web"], env=dict(pg_env, DNDSHARE_BROWSER_SMOKE="1"))
    if failure:
        raise failure


def models(env):
    blender = env.get("BLENDER_BIN") or shutil.which("blender")
    app = Path("/Applications/Blender.app/Contents")
    if not blender and (app / "MacOS/Blender").is_file():
        blender = str(app / "MacOS/Blender")
    if not blender:
        raise RuntimeError("Model tests require Blender; set BLENDER_BIN or put blender on PATH")
    python = env.get("MODEL_PYTHON")
    bundled = sorted((app / "Resources").glob("*/python/bin/python3.*"))
    python = python or (str(bundled[-1]) if bundled else sys.executable)
    miniature_runtime = ROOT / "models/creatures/.generation-runtime/bin/python"
    miniature_python = env.get("MODEL_PYTHON") or (str(miniature_runtime) if miniature_runtime.is_file() else python)
    run([miniature_python, "-m", "unittest", "discover", "-s", "scripts/creatures", "-p", "test_lod_silhouette.py"],
        env=dict(env, DNDSHARE_TEST_MODELS="1"))
    run([miniature_python, "-m", "unittest", "discover", "-s", "scripts/creatures", "-p", "test_native_geometry.py"],
        env=dict(env, DNDSHARE_TEST_MODELS="1"))
    failures = []
    geometry_tests = sorted((ROOT / "scripts/maps").glob("test*.py"))
    geometry_tests.append(ROOT / "scripts/creatures/test_source_pose_cleanup.py")
    for file in geometry_tests:
        if re.search(r"(^[ \t]*import (bpy|bmesh)|^[ \t]*from mathutils)", file.read_text(), re.M):
            expression = f"import sys,runpy; sys.path.insert(0,{str(file.parent)!r}); sys.argv=[{str(file)!r}]; runpy.run_path({str(file)!r},run_name='__main__')"
            command = [blender, "--background", "--factory-startup", "-t", "2", "--python-exit-code", "1", "--python-expr", expression]
        else:
            command = [python, file]
        try:
            run(command, env=env)
        except subprocess.CalledProcessError:
            failures.append(file.name)
    if failures:
        raise RuntimeError("Failed model tests: " + ", ".join(failures))
    browser(env, "models")


def stock_db(env, snapshot):
    compose = ROOT / "compose"
    wrapper = compose / ("gradlew.bat" if os.name == "nt" else "gradlew")
    run([wrapper, ":data:jvmTest", "-PstockCatalogue", "--tests", "ru.dndshare.data.StockCatalogueTest"],
        cwd=compose, env=dict(env, DNDSHARE_STOCK_CATALOGUE=str(snapshot)))
    matrix = compose / "build" / "stock-parity" / "commands.json"
    with postgres(env) as pg_env:
        run(["go", "test", "-count=1", "-v", "-run", "^TestStockCataloguePostgres$", "./internal/web"],
            env=dict(pg_env, DNDSHARE_STOCK_MATRIX=str(matrix)))


COMPOSE_CASES = "Release|Creation|Shared|ProfileSwap|Handoff|PriorCommand|MasterGuide|Party|MixedParty|RoleAcceptance|Defenses|RosterVitals|DndConditions|Display|DisplayMaterials|DisplayControls|DisplayLinks|MapScreen|Atlas|NpcImpact|Reserves|Chat|Round|Exchange|Stock|InventoryInstance|WeaponInventory|ManualAction|Formula|Cast|Resources|RestDice|ResourceRace|Admin|Catalogue|Snapshots|Progression|ClassPath|Replacement|RedWeapon|RedImpact|RedAmmo|RedRole|RedChecks|RedRecords".split("|")


def check_go_events(lines, expected):
    """Report only Go results. Browser output includes expected errors and retries."""
    passed, rejected = set(), set()
    for line in lines:
        try:
            event = json.loads(line)
        except json.JSONDecodeError as error:
            raise RuntimeError("Invalid go test event stream") from error
        if not isinstance(event, dict) or not isinstance(event.get("Action"), str):
            raise RuntimeError("Invalid go test event")
        if "Output" in event:
            print(event["Output"], end="", flush=True)
        name = event.get("Test")
        if not name:
            continue
        if event["Action"] in ("skip", "fail"):
            rejected.add(name)
        elif event["Action"] == "pass" and "/" not in name:
            passed.add(name)
            print(f"Verified groups {len(passed & expected)}/{len(expected)}: {name}", flush=True)
    if rejected or expected != passed:
        raise RuntimeError(f"Incomplete Go checks. Missing {sorted(expected - passed)}, "
                           f"failed or skipped {sorted(rejected)}, unexpected {sorted(passed - expected)}")


def run_browser_db(command, *, env, expected):
    print("\n> " + " ".join(command), flush=True)
    with subprocess.Popen(command, cwd=ROOT, env=project_environment(ROOT, env), stdout=subprocess.PIPE,
                          text=True, encoding="utf-8") as process:
        try:
            check_go_events(process.stdout, expected)
        except BaseException:
            if process.poll() is None:
                process.kill()
            raise
        if process.wait():
            raise subprocess.CalledProcessError(process.returncode, command)
    print(f"Verified all {len(expected)} requested groups", flush=True)


def vue_db(env, site, matrix, *, baseline):
    output = Path(env.get("DND_COMPOSE_OUTPUT") or ROOT / "build" / "vue-db").resolve()
    with postgres(env) as pg_env:
        run_browser_db(["go", "test", "-count=1", "-json", "-timeout", "10m", "-run", "^TestVueSheetsPostgres$", "./internal/web"],
            expected={"TestVueSheetsPostgres"},
            env=dict(pg_env, DND_COMPOSE_RELEASE=str(site), DND_COMPOSE_OUTPUT=str(output), DND_VUE_MATRIX=str(matrix),
                     DND_WIZARD_BASELINE="1" if baseline else "0"))


SPLIT_ONLY = {"Handoff", "PriorCommand", "MixedParty"}
DEV_CASES = {"NpcImpact", "Exchange", "Stock", "InventoryInstance", "WeaponInventory", "ManualAction", "Replacement", "RedAmmo", "RedWeapon", "RedImpact", "Cast", "Creation", "Shared", "Display", "DisplayMaterials", "DisplayControls", "DisplayLinks", "MapScreen", "Atlas", "RosterVitals", "DndConditions"}


def compose_db(env, site, requested=None, *, dev=False):
    if dev and (site is not None or not requested or not set(requested) <= DEV_CASES):
        raise ValueError("uiDev requires explicit supported groups without a release site")
    prefix = "TestDevCompose" if dev else "TestCompose"
    cases = list(requested or COMPOSE_CASES)
    if not dev and site.name != "split":
        cases = [case for case in cases if case not in SPLIT_ONLY]
    folder = "compose-dev-db" if dev else "compose-db"
    output = Path(env.get("DND_COMPOSE_OUTPUT") or ROOT / "build" / folder).resolve()
    with postgres(env) as pg_env:
        run_browser_db(["go", "test", "-count=1", "-json", "-timeout", "20m", "-run", "^" + prefix + "(" + "|".join(cases) + ")Postgres$", "./internal/web"],
            expected={prefix + case + "Postgres" for case in cases},
            env=dict(pg_env, DND_COMPOSE_RELEASE="" if dev else str(site),
                     DND_COMPOSE_UI_DEV="1" if dev else "", DND_COMPOSE_OUTPUT=str(output)))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("profile", nargs="?", default="fast", choices=["fast", "db", "compose-db", "vue-db", "stock-db", "browser", "models", "mechanics", "all"])
    parser.add_argument('--full', action='store_true', help='broad profile, only after a direct user request')
    parser.add_argument("--dev", action="store_true", help="run selected compose-db cases on :shared:uiDev without release validation")
    parser.add_argument("--site", type=Path, help="staged split, primary or standalone directory for compose-db or vue-db")
    matrices = parser.add_mutually_exclusive_group()
    matrices.add_argument("--matrix", type=Path, help="local parity/wizard.mjs matrix for vue-db")
    matrices.add_argument("--wizard-baseline", action="store_true", help="replay the pinned offline wizard matrix in vue-db")
    parser.add_argument("--snapshot", type=Path, help="local catalogue_audit.py snapshot for stock-db")
    parser.add_argument("--case", action="append", choices=COMPOSE_CASES,
                        help="run a named compose-db group, repeat for more. Omit for release validation")
    args = parser.parse_args()
    if args.case and args.profile != "compose-db":
        parser.error("--case is only used by compose-db")
    if args.case and len(set(args.case)) != len(args.case):
        parser.error("specify each --case only once")
    if args.profile == "stock-db":
        if args.snapshot is None or not args.snapshot.is_file():
            parser.error("stock-db requires --snapshot pointing at a local catalogue JSON file")
        args.snapshot = args.snapshot.resolve()
    elif args.snapshot is not None:
        parser.error("--snapshot is only used by stock-db")
    if args.profile == "vue-db":
        if not args.wizard_baseline:
            if args.matrix is None or not args.matrix.is_file():
                parser.error("vue-db requires --wizard-baseline or --matrix generated by node parity/wizard.mjs")
            args.matrix = args.matrix.resolve()
    elif args.matrix is not None or args.wizard_baseline:
        parser.error("--matrix and --wizard-baseline are only used by vue-db")
    if args.dev:
        if args.profile != "compose-db" or args.site or not args.case or not set(args.case) <= DEV_CASES:
            parser.error("--dev requires compose-db, no --site and explicit --case from " + ", ".join(sorted(DEV_CASES)))
        dev_root = ROOT / "compose" / "build" / "ui-dev"
        if not all((dev_root / name).is_file() for name in ("index.html", "dndshare.js")) or (dev_root / "worker.js").exists():
            parser.error("build :shared:uiDev before using --dev")
    elif args.profile in {"compose-db", "vue-db"}:
        if args.site is None:
            parser.error(args.profile + " requires --site")
        args.site = args.site.resolve()
        site = args.site
        if site.name != "split" and SPLIT_ONLY.intersection(args.case or []):
            parser.error("Vue handoff cases require a staged split site")
        if (site.name not in {"split", "primary", "standalone"} or not site.parent.name.startswith("run-")
                or site.parent.parent.name != "web-switch"
                or not all((site / file).is_file() for file in ("compose.html", "dnd-worker.js"))
                or (site / "index.html").is_file() != (site.name == "split")
                or (site / "legacy.html").is_file() != (site.name == "primary")):
            parser.error("expected a staged build/web-switch/run-*/{split,primary,standalone} site")
    elif args.site is not None:
        parser.error("--site is only used by compose-db or vue-db")
    if args.profile in {'fast', 'browser', 'all'} and not args.full:
        parser.error('Broad profiles require --full after a direct user request. Use scripts/ui.py focus with explicit files for normal work.')
    env = dict(os.environ, PYTHONDONTWRITEBYTECODE="1")
    env.pop("DND_COMPOSE_UI_DEV", None)
    env.setdefault("GOCACHE", str(Path(tempfile.gettempdir()) / "dndshare-go-cache"))
    stages = {
        "backend": lambda: backend(env, args.profile in ["db", "all"]),
        "frontend": lambda: frontend(env, args.profile == "fast"),
        "scripts": lambda: scripts(env),
        "wiki": lambda: run([sys.executable, "scripts/check-wiki.py", "--strict"], env=env),
        "browser": lambda: browser(env),
        "models": lambda: models(env),
        "mechanics": lambda: run([sys.executable, "scripts/mechanics/run.py"], env=env),
    }
    selected = {"vue-db": ["vue-db"], "stock-db": ["stock-db"], "compose-db": ["compose-db"], "fast": ["backend", "frontend", "scripts", "wiki"], "db": ["backend"], "browser": ["browser"], "models": ["models"], "mechanics": ["mechanics"], "all": list(stages)}[args.profile]
    if args.profile == "vue-db":
        if args.wizard_baseline:
            from wizard_baseline import restore
            args.matrix = restore()
        stages["vue-db"] = lambda: vue_db(env, args.site, args.matrix, baseline=args.wizard_baseline)
    if args.profile == "compose-db":
        stages["compose-db"] = lambda: compose_db(env, args.site, args.case, dev=args.dev)
        if args.case:
            print("Focused compose-db checks only: " + ", ".join(args.case), flush=True)
    if args.profile == "stock-db":
        stages["stock-db"] = lambda: stock_db(env, args.snapshot)
    results = []
    for name in selected:
        start = time.monotonic()
        try:
            stages[name]()
            results.append({"stage": name, "status": "passed", "seconds": round(time.monotonic() - start, 2)})
        except (subprocess.CalledProcessError, RuntimeError, OSError) as error:
            print(f"{name}: {error}", file=sys.stderr)
            results.append({"stage": name, "status": "failed", "seconds": round(time.monotonic() - start, 2)})
    if args.case:
        results[0]["cases"] = args.case
        results[0]["focused"] = True
        results[0]["site"] = "uiDev" if args.dev else args.site.name
    print("\nTest profile " + args.profile + ":\n" + json.dumps(results, indent=2), flush=True)
    return int(any(result["status"] != "passed" for result in results))


if __name__ == "__main__":
    raise SystemExit(main())
