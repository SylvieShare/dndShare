"""Run the sheet-mechanics checks for the Vue and Compose clients."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
HERE = Path(__file__).resolve().parent
COMPOSE_SOURCES = {
    ":rules:jvmTest": ("rules/src/jvmTest/kotlin",),
    ":data:jvmTest": ("data/src/jvmTest/kotlin",),
    ":shared:testAndroidHostTest": ("shared/src/commonTest/kotlin", "shared/src/androidHostTest/kotlin"),
}


def compose_filters(compose, suites):
    groups = {}
    for suite in suites:
        for task, classes in suite["compose"].items():
            if task not in COMPOSE_SOURCES or not isinstance(classes, list) or not classes:
                raise ValueError(f"Invalid Compose test group: {task}")
            for name in classes:
                if not re.fullmatch(r"[a-zA-Z_]\w*(\.[a-zA-Z_]\w*)+", name, re.ASCII):
                    raise ValueError(f"Expected a qualified Compose test class: {name}")
                path = Path(*name.split(".")).with_suffix(".kt")
                matches = [source for source in COMPOSE_SOURCES[task] if (compose / source / path).is_file()]
                if len(matches) != 1:
                    raise ValueError(f"Expected one test source for {task} {name}, found {matches}")
                groups.setdefault(task, set()).add(name)
    if not groups:
        raise ValueError("No Compose mechanics tests")
    return [arg for task, names in sorted(groups.items())
            for arg in [task, *(item for name in sorted(names) for item in ("--tests", name))]]


def run(command, cwd=ROOT):
    subprocess.run([str(part) for part in command], cwd=cwd, check=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--client", choices=["web", "android", "both"], default="both")
    args = parser.parse_args()
    suites = json.loads((HERE / "suites.json").read_text(encoding="utf8"))
    compose = ROOT / "compose"
    android_checks = compose_filters(compose, suites) if args.client in ("both", "android") else []
    run([sys.executable, "-m", "unittest", "discover", "-s", HERE])
    run(["go", "test", "./scripts/mechanics/editor-schema", "./scripts/mechanics/catalogue-cleanup", "./internal/store", "-run",
         "StatusSave|PreparedCharacterRoll|ApplicationHealing|ApplicationConcentration|ApplicationFormula|FeatCanRecreate|StatusDurationKeeps|WeaponCleanup|RemoveOnlyReviewed|SpellEffectBindings|RepeatSaveFreezes"])
    if os.environ.get("DNDSHARE_TEST_DSN"):
        run(["go", "test", "-count=1", "./internal/web", "-run", "^(TestStatusSaveLostResponsePostgres|TestAuthoredEffectBindingsPostgres)$"])
    if args.client in ("both", "web"):
        web = ROOT / "frontend"
        files = sorted({path for suite in suites for path in suite["web"]})
        for path in files:
            if not (web / path).is_file():
                raise FileNotFoundError(path)
        shared = sorted((web / "tests/game-mechanics").glob("*.test.js"))
        run(["node", "node_modules/vitest/vitest.mjs", "run", *(p.relative_to(web) for p in shared), *files], web)
        run(["node", "scripts/character-rules-fixtures.mjs", "--check"], web)
        run(["node", "node_modules/@playwright/test/cli.js", "test", "--project=ui", "--timeout=90000", "tests/game-mechanics",
             "tests/tutorials/status-mechanics.spec.js", "tests/tutorials/potion-use.spec.js", "tests/tutorials/spell-applications.spec.js",
             "tests/tutorials/application-targets.spec.js", "tests/weapon-charges/weapon-use.spec.js",
             "tests/weapon-charges/luck-blade.spec.js"], web)
    if android_checks:
        gradle = compose / ("gradlew.bat" if os.name == "nt" else "gradlew")
        run([gradle, "--console=plain", "--max-workers=2", "--build-cache", *android_checks], compose)


if __name__ == "__main__":
    main()
