"""Focused tests for compact reports. No SDK, browser or chat log needed."""
from contextlib import redirect_stdout
from datetime import datetime
from io import StringIO
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

from check_run import Checks, main as check
import ui_cycle
from usage_summary import instant, summarize


class ChecksTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.directory = Path(temp.name)
        self.checks = Checks(self.directory, os.environ.copy())

    def test_waits_and_preserves_a_large_failure_log_with_exact_exit(self):
        code = ("import sys,time; print('e: Main.kt:12: bad type',file=sys.stderr); "
                "print('x'*120000); time.sleep(.05); print('end'); sys.exit(7)")
        with redirect_stdout(StringIO()) as output, self.assertRaises(subprocess.CalledProcessError) as caught:
            self.checks.run("compile", sys.executable, "-c", code)
        self.assertEqual(caught.exception.returncode, 7)
        self.assertIn("Main.kt:12", output.getvalue())
        self.assertIn("end", output.getvalue())
        self.assertLess(len(output.getvalue()), 2500)
        record, = json.loads((self.directory / "steps.json").read_text())
        self.assertEqual(record["status"], "failed")
        self.assertEqual(record["exitCode"], 7)
        self.assertGreater((self.directory / record["log"]).stat().st_size, 120000)

    def test_success_and_failure_are_decided_by_exit_not_log_text(self):
        with redirect_stdout(StringIO()) as output:
            self.checks.run("ok", sys.executable, "-c", "print('expected error'); print('BUILD SUCCESSFUL')")
            with self.assertRaises(FileNotFoundError):
                self.checks.run("missing", self.directory / "nonexistent-executable")
        self.assertIn("BUILD SUCCESSFUL", output.getvalue())
        self.assertNotIn("expected error", output.getvalue())
        self.assertEqual([entry["status"] for entry in self.checks.stages], ["passed", "failed"])

    def test_summary_does_not_hide_counts(self):
        with redirect_stdout(StringIO()) as output:
            self.checks.run("suite", sys.executable, "-c", "print('Ran 10 tests in 0.3s')")
        self.assertIn("Ran 10 tests", output.getvalue())

    def test_runs_started_at_the_same_instant_keep_separate_reports(self):
        started = datetime(2026, 12, 31, 12)
        with (
            patch("check_run.ROOT", self.directory),
            patch("check_run.datetime") as clock,
            patch("check_run.project_environment", return_value=os.environ.copy()),
            redirect_stdout(StringIO()),
        ):
            clock.now.return_value = started
            for value in ("first", "second"):
                self.assertEqual(check(["--", sys.executable, "-c", f"print({value!r})"]), 0)
        reports = list((self.directory / "build/check-runs").iterdir())
        self.assertEqual(len(reports), 2)
        self.assertEqual(
            {(report / "01-check.log").read_text().strip() for report in reports}, {"first", "second"},
        )

    def test_interruption_is_not_success(self):
        with patch("check_run.subprocess.run", side_effect=KeyboardInterrupt), self.assertRaises(KeyboardInterrupt):
            self.checks.run("stopped", "test")
        self.assertEqual(self.checks.stages[0]["status"], "interrupted")

    def test_ui_batch_runs_each_case_once_and_stops_before_visual_on_error(self):
        (self.directory / "index.html").touch()
        args = ["quick", "--vue-dist", str(self.directory), "--smoke", "stats",
                "--smoke", "stats", "--smoke", "weapons"]
        with patch.object(ui_cycle, "HISTORY", self.directory), redirect_stdout(StringIO()), \
                patch.object(ui_cycle, "revision", return_value="ab"), \
                patch("ui_cycle.subprocess.check_output", return_value=b""), \
                patch.object(Checks, "run", side_effect=[None, None, subprocess.CalledProcessError(9, [])]) as run:
            self.assertEqual(ui_cycle.main(args), 9)
        self.assertEqual([call.args[0] for call in run.call_args_list], ["gradle", "stats", "weapons"])
        self.assertIn("--max-workers=2", run.call_args_list[0].args)
        meta = json.loads(next(self.directory.glob("*/run.json")).read_text())
        self.assertEqual(meta["status"], "failed")
        self.assertEqual(meta["smoke"], ["stats", "weapons"])


    def test_quick_smoke_only_does_not_build_vue_or_release(self):
        with patch.object(ui_cycle, "HISTORY", self.directory), redirect_stdout(StringIO()), \
                patch.object(ui_cycle, "revision", return_value="ab"), \
                patch("ui_cycle.subprocess.check_output", return_value=b""), \
                patch.object(Checks, "run") as run:
            self.assertEqual(ui_cycle.main(["quick", "--smoke-only", "--smoke", "icon-cache",
                                            "--smoke", "offline-handbook", "--smoke", "icon-cache"]), 0)
        self.assertEqual([call.args[0] for call in run.call_args_list], ["gradle", "icon-cache", "offline-handbook"])
        self.assertIn(":shared:uiDev", run.call_args_list[0].args)
        for call in run.call_args_list[1:]:
            self.assertIn("--dev", call.args)
        meta = json.loads(next(self.directory.glob("*/run.json")).read_text(encoding="utf8"))
        self.assertTrue(meta["smoke_only"])
        self.assertEqual(meta["status"], "passed")


class UsageTest(unittest.TestCase):
    def test_only_deltas_in_the_interval_are_counted(self):
        def record(hour):
            return json.dumps(dict(type="token_usage_record", timestamp=f"2026-01-01T0{hour}:00:00Z",
                payload=dict(usage=dict(input_tokens=12000, cached_input_tokens=1500, output_tokens=30,
                                        reasoning_output_tokens=10), thread_token_usage=dict(total_tokens=999999)))).encode()
        lines = [record(0), b'{"type":"response_item","text":"token_usage_record"}', record(1), record(2)]
        result = summarize(lines, instant("2026-01-01T04:00:00+03:00"), instant("2026-01-01T02:00:00Z"))
        self.assertEqual(result, dict(calls=1, fresh_input=10500, cached_input=1500, output=30,
                                     large_inputs=1, large_input_tokens=10500, uncached_plus_output=10530))

    def test_empty_interval_and_missing_timezone_are_rejected(self):
        with self.assertRaises(ValueError):
            summarize([], instant("2026-01-01T00:00:00Z"))
        with self.assertRaises(ValueError):
            instant("2026-01-01T00:00:00")


if __name__ == "__main__":
    unittest.main()
