"""Dispatch checks for the focused release profile. Never start a database or browser here."""
import contextlib
import io
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import test as runner


class ComposeReleaseProfile(unittest.TestCase):
    def dispatch(self, *args):
        with patch("sys.argv", ["test.py", *args]), contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return runner.main()

    def test_requires_split_site_and_rejects_mixed_profiles(self):
        for args in [("compose-db",), ("compose-db", "--site", "."), ("db", "--site", "."), ("browser",)]:
            with self.subTest(args=args), self.assertRaises(SystemExit) as stopped:
                self.dispatch(*args)
            self.assertEqual(stopped.exception.code, 2)

    def test_only_selected_test_uses_release_path(self):
        with tempfile.TemporaryDirectory() as root:
            site = Path(root) / "web-switch" / "run-test" / "split"
            site.mkdir(parents=True)
            for name in ("index.html", "compose.html", "dnd-worker.js"):
                (site / name).touch()
            with patch.object(runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run") as run:
                self.assertEqual(self.dispatch("compose-db", "--site", str(site)), 0)
                run.assert_called_once()
                self.assertEqual(run.call_args.args[0], ["go", "test", "-count=1", "-v", "-run", "^TestCompose(Release|Party|Chat|Round|Exchange|Stock)Postgres$", "./internal/web"])
                self.assertEqual(run.call_args.kwargs["env"]["DND_COMPOSE_RELEASE"], str(site.resolve()))


if __name__ == "__main__":
    unittest.main()
