"""Wait for a check, archive its full output and print a bounded summary."""
import argparse
from collections import deque
from datetime import datetime
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time

from dev.common import write_json
from toolchain import project_environment

ROOT = Path(__file__).resolve().parents[1]
ANSI = re.compile(r"\x1b\[[0-9;]*[a-zA-Z]")
FAILURE = re.compile(
    r"^e: |^error\b|^--- FAIL:|^FAIL[: ]|^\s*FAILURE:|\bFAILED\b|"
    r"\b(?:[A-Za-z]*Error|[A-Za-z]*Exception):|\.go:\d+[: ]|^✖ |^fatal:|ошибка", re.I
)
SUMMARY = re.compile(
    r"^BUILD SUCCESSFUL|^Verified |^Captured \d+|^Tests run:|^Ran \d+ tests? in |"
    r"^Architecture OK|^Component versions match|^\d+ shared character rule fixtures match|"
    r"^(?:ℹ |# )(?:pass|fail|skipped) \d+|^\d+ errors?, \d+ warnings?|^Wiki check passed"
)


def excerpt(log, failed):
    """Keep the first concrete failure, a little context and the final diagnostic."""
    head, tail, stats = [], deque(maxlen=3), deque(maxlen=4)
    with log.open(encoding="utf-8", errors="replace") as stream:
        while chunk := stream.readline(16384):
            line = ANSI.sub("", chunk).strip()
            if not line:
                continue
            if len(line) > 220:
                line = line[:160] + " … " + line[-55:]
            if SUMMARY.search(line):
                stats.append(line)
            if failed:
                tail.append(line)
                if len(head) < 6 and (FAILURE.search(line) or 0 < len(head) < 3):
                    head.append(line)
    return list(dict.fromkeys([*head, *tail] if failed else stats))


class Checks:
    """One synchronous process per stage. A log message is never an exit code."""

    def __init__(self, directory, env):
        self.directory = directory
        self.env = env
        self.stages = []

    def save(self):
        write_json(self.directory / "steps.json", self.stages)

    def run(self, label, *command, cwd=ROOT):
        if not re.fullmatch(r"[a-zA-Z0-9_-]+", label):
            raise ValueError("Invalid stage name")
        log = self.directory / f"{len(self.stages) + 1:02d}-{label}.log"
        stage = {"name": label, "log": log.name, "status": "running"}
        self.stages.append(stage)
        self.save()
        started = time.monotonic()
        try:
            with log.open("xb") as output:
                result = subprocess.run(command, cwd=cwd, env=self.env, stdout=output,
                                        stderr=subprocess.STDOUT, check=False)
            stage["exitCode"] = result.returncode
            stage["status"] = "passed" if result.returncode == 0 else "failed"
        except KeyboardInterrupt:
            stage["status"] = "interrupted"
            raise
        except OSError as error:
            stage.update(status="failed", error=str(error))
            raise
        finally:
            stage["seconds"] = round(time.monotonic() - started, 2)
            self.save()
        failed = result.returncode != 0
        lines = excerpt(log, failed)
        print(f"{label} {stage['status']} ({stage['seconds']}s, exit {result.returncode})",
              *lines, sep="\n", flush=True)
        if failed:
            print("Log:", log, flush=True)
            raise subprocess.CalledProcessError(result.returncode, command)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", nargs=argparse.REMAINDER, help="-- executable arg ...")
    args = parser.parse_args(argv)
    cmd = args.command
    if cmd[:1] == ["--"]:
        cmd = cmd[1:]
    if not cmd:
        parser.error("specify a command")
    history = ROOT / "build/check-runs"
    history.mkdir(parents=True, exist_ok=True)
    timestamp = datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    directory = Path(tempfile.mkdtemp(prefix=timestamp + "-", dir=history))
    env = project_environment(ROOT)
    if os.name == "nt" and cmd[0] == "node":
        cmd[0] = str(Path(env["PATH"].split(os.pathsep)[0]) / "node.exe")
    print("Logs:", directory, flush=True)
    try:
        Checks(directory, env).run("check", *cmd, cwd=Path.cwd())
    except subprocess.CalledProcessError as error:
        return error.returncode
    except OSError as error:
        print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
