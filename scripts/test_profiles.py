"""Dispatch checks for the focused release profile. Never start a database or browser here."""
import contextlib
import io
import re
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import test as runner


class ComposeReleaseProfile(unittest.TestCase):
    def dispatch(self, *args):
        with patch("sys.argv", ["test.py", *args]), contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return runner.main()

    def test_backend_does_not_inherit_browser_or_matrix_inputs(self):
        env = {"DND_COMPOSE_RELEASE": "standalone", "DND_COMPOSE_UI_DEV": "1", "DND_VUE_MATRIX": "matrix.json",
               "DNDSHARE_STOCK_MATRIX": "stock.json", "GOCACHE": "cache"}
        for database in [True, False]:
            with patch.object(runner, "postgres", side_effect=lambda values: contextlib.nullcontext(
                    dict(values, DNDSHARE_TEST_REQUIRED="1"))), patch.object(runner, "run") as run:
                runner.backend(env, database)
                self.assertEqual(len(run.call_args_list), 3)
                for call in run.call_args_list:
                    self.assertEqual(set(call.kwargs["env"]).intersection(env), {"GOCACHE"})
                self.assertEqual("DNDSHARE_TEST_REQUIRED" in run.call_args_list[0].kwargs["env"], database)
                self.assertEqual(env["DND_COMPOSE_RELEASE"], "standalone")

    def test_group_results_ignore_browser_messages_and_reject_skips(self):
        output = '{"Action":"output","Output":"failed request, --- FAIL: Example"}'
        passed = '{"Action":"pass","Test":"Example"}'
        with contextlib.redirect_stdout(io.StringIO()):
            runner.check_go_events([output, '{"Action":"pass","Test":"Example/part"}', passed], {"Example"})
            for events in [[], [output], [passed, "{"], [passed, "{}"], [passed, '{"Action":"skip","Test":"Example/part"}'],
                           [passed, '{"Action":"fail","Test":"Example/part"}'],
                           [passed, '{"Action":"pass","Test":"Unrelated"}']]:
                with self.subTest(events=events), self.assertRaises(RuntimeError):
                    runner.check_go_events(events, {"Example"})

    def test_requires_staged_site_and_rejects_mixed_profiles(self):
        for args in [("compose-db",), ("compose-db", "--site", "."), ("db", "--site", "."), ("browser",)]:
            with self.subTest(args=args), self.assertRaises(SystemExit) as stopped:
                self.dispatch(*args)
            self.assertEqual(stopped.exception.code, 2)

    def test_main_host_modes_require_exact_inventory_and_exclude_vue_handoff(self):
        for mode in ("primary", "standalone"):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as root:
                site = Path(root) / "web-switch" / "run-test" / mode
                site.mkdir(parents=True)
                for name in ("compose.html", "dnd-worker.js"):
                    (site / name).touch()
                if mode == "primary":
                    (site / "legacy.html").touch()
                with patch.object(runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run_browser_db") as run:
                    self.assertEqual(self.dispatch("compose-db", "--site", str(site)), 0)
                    pattern = run.call_args.args[0][-2]
                    self.assertNotIn("Handoff", pattern)
                    self.assertNotIn("PriorCommand", pattern)
                    self.assertIn("MasterGuide", pattern)
                    self.assertIn("ProfileSwap", pattern)
                    self.assertEqual(run.call_args.kwargs["env"]["DND_COMPOSE_RELEASE"], str(site.resolve()))
                    (site / "index.html").touch()
                    with self.assertRaises(SystemExit):
                        self.dispatch("compose-db", "--site", str(site))
                    run.assert_called_once()

    def test_mismatched_fallback_or_missing_worker_fails_before_database_start(self):
        for mode, extra in (("primary", ()), ("standalone", ("legacy.html",)),
                            ("split", ("index.html", "legacy.html")), ("vue", ("index.html",))):
            with self.subTest(mode=mode), tempfile.TemporaryDirectory() as root:
                site = Path(root) / "web-switch" / "run-test" / mode
                site.mkdir(parents=True)
                for name in ("compose.html", "dnd-worker.js", *extra):
                    (site / name).touch()
                with patch.object(runner, "postgres") as database, self.assertRaises(SystemExit):
                    self.dispatch("compose-db", "--site", str(site))
                database.assert_not_called()
        with tempfile.TemporaryDirectory() as root:
            site = Path(root) / "web-switch" / "run-test" / "standalone"
            site.mkdir(parents=True)
            (site / "compose.html").touch()
            with patch.object(runner, "postgres") as database, self.assertRaises(SystemExit):
                self.dispatch("compose-db", "--site", str(site))
            database.assert_not_called()

    def test_stock_requires_local_snapshot(self):
        for args in [("stock-db",), ("stock-db", "--snapshot", "."), ("db", "--snapshot", ".")]:
            with self.subTest(args=args), self.assertRaises(SystemExit) as stopped:
                self.dispatch(*args)
            self.assertEqual(stopped.exception.code, 2)

    def test_stock_exports_before_postgres(self):
        with tempfile.TemporaryDirectory() as root:
            snapshot = Path(root) / "catalogue inputs.json"
            snapshot.touch()
            with patch.object(runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run") as run:
                self.assertEqual(self.dispatch("stock-db", "--snapshot", str(snapshot)), 0)
                export, replay = run.call_args_list
                self.assertEqual(export.kwargs["env"]["DNDSHARE_STOCK_CATALOGUE"], str(snapshot.resolve()))
                self.assertIn("-PstockCatalogue", export.args[0])
                self.assertIn("^TestStockCataloguePostgres$", replay.args[0])
                self.assertEqual(Path(replay.kwargs["env"]["DNDSHARE_STOCK_MATRIX"]),
                                 runner.ROOT / "compose/build/stock-parity/commands.json")

    def test_vue_replay_is_explicit_and_never_fetches_a_matrix(self):
        with tempfile.TemporaryDirectory() as root:
            site=Path(root) / "web-switch" / "run-test" / "standalone"
            site.mkdir(parents=True)
            for name in ("compose.html", "dnd-worker.js"):
                (site / name).touch()
            matrix=Path(root) / "wizard sample.json"
            matrix.touch()
            for flags in (["vue-db", "--site", str(site)], ["vue-db", "--matrix", str(matrix)],
                          ["compose-db", "--site", str(site), "--matrix", str(matrix)],
                          ["vue-db", "--site", str(site), "--matrix", str(matrix), "--case", "Release"]):
                with patch.object(runner, "postgres") as database, self.assertRaises(SystemExit):
                    self.dispatch(*flags)
                database.assert_not_called()
            with patch.object(runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run_browser_db") as run:
                self.assertEqual(self.dispatch("vue-db", "--site", str(site), "--matrix", str(matrix)), 0)
                run.assert_called_once()
                self.assertIn("^TestVueSheetsPostgres$", run.call_args.args[0])
                self.assertEqual(run.call_args.kwargs["env"]["DND_VUE_MATRIX"], str(matrix.resolve()))
                self.assertEqual(run.call_args.kwargs["env"]["DND_WIZARD_BASELINE"], "0")
                self.assertEqual(run.call_args.kwargs["env"]["DND_COMPOSE_RELEASE"], str(site.resolve()))

    def test_pinned_matrix_is_explicit_and_never_combined_with_custom_input(self):
        with tempfile.TemporaryDirectory() as root:
            site = Path(root) / "web-switch" / "run-test" / "standalone"
            site.mkdir(parents=True)
            for name in ("compose.html", "dnd-worker.js"):
                (site / name).touch()
            matrix = Path(root) / "pinned.json"
            with patch("wizard_baseline.restore", return_value=matrix) as restore, patch.object(
                    runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run_browser_db") as run:
                self.assertEqual(self.dispatch("vue-db", "--site", str(site), "--wizard-baseline"), 0)
                self.assertEqual(run.call_args.kwargs["env"]["DND_VUE_MATRIX"], str(matrix))
                self.assertEqual(run.call_args.kwargs["env"]["DND_WIZARD_BASELINE"], "1")
                for args in [("compose-db", "--site", str(site)), ("vue-db", "--matrix", str(matrix)), ("vue-db",)]:
                    with self.assertRaises(SystemExit):
                        self.dispatch(*args, "--wizard-baseline")
                restore.assert_called_once_with()
                run.assert_called_once()

    def test_development_is_explicit_and_never_uses_release_groups(self):
        for args in (["compose-db"], ["db"], ["compose-db", "--case", "Release"],
                     ["compose-db","--case","Handoff"], ["compose-db","--case","Stock","--site","split"]):
            with patch.object(runner,"postgres") as database, self.assertRaises(SystemExit):
                self.dispatch(*args, "--dev")
            database.assert_not_called()
        with tempfile.TemporaryDirectory() as root:
            dev = Path(root) / "compose" / "build" / "ui-dev"
            dev.mkdir(parents=True)
            for name in ("index.html", "dndshare.js"):
                (dev / name).touch()
            with patch.object(runner,"ROOT",Path(root)), patch.object(runner,"postgres",return_value=contextlib.nullcontext({})), patch.object(runner,"run_browser_db") as run:
                self.assertEqual(self.dispatch("compose-db","--dev","--case","NpcImpact"),0)
                self.assertEqual(run.call_args.kwargs["expected"], {"TestDevComposeNpcImpactPostgres"})
                self.assertEqual(run.call_args.kwargs["env"]["DND_COMPOSE_RELEASE"], "")
                self.assertEqual(run.call_args.kwargs["env"]["DND_COMPOSE_UI_DEV"], "1")
                self.assertIn("^TestDevCompose(NpcImpact)Postgres$",run.call_args.args[0])
                self.assertEqual(self.dispatch("compose-db","--dev","--case","Creation","--case","Shared"),0)
                self.assertEqual(run.call_args.kwargs["expected"], {"TestDevComposeCreationPostgres", "TestDevComposeSharedPostgres"})
                self.assertIn("^TestDevCompose(Creation|Shared)Postgres$",run.call_args.args[0])
                (dev / "worker.js").touch()
                with self.assertRaises(SystemExit):
                    self.dispatch("compose-db","--dev","--case","Stock")
        supplied = (runner.ROOT / "internal/web/compose_dev_test.go").read_text(encoding="utf-8")
        self.assertCountEqual(runner.DEV_CASES,re.findall(r"^func TestDevCompose(\w+)Postgres\(",supplied,re.M))

    def test_selected_groups_are_exact_and_reported_as_focused(self):
        with tempfile.TemporaryDirectory() as root:
            site = Path(root) / "web-switch" / "run-test" / "split"
            site.mkdir(parents=True)
            for name in ("index.html", "compose.html", "dnd-worker.js"):
                (site / name).touch()
            args = ["test.py", "compose-db", "--site", str(site), "--case", "Snapshots", "--case", "Catalogue"]
            with patch.object(runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run_browser_db") as run:
                with patch("sys.argv", args), contextlib.redirect_stdout(io.StringIO()) as output:
                    self.assertEqual(runner.main(), 0)
                self.assertIn("^TestCompose(Snapshots|Catalogue)Postgres$", run.call_args.args[0])
                self.assertEqual(run.call_args.kwargs["expected"], {"TestComposeSnapshotsPostgres", "TestComposeCataloguePostgres"})
                self.assertIn('"focused": true', output.getvalue())

    def test_invalid_selection_fails_before_database_start(self):
        with tempfile.TemporaryDirectory() as root:
            site = Path(root) / "web-switch" / "run-test" / "standalone"
            site.mkdir(parents=True)
            for name in ("compose.html", "dnd-worker.js"):
                (site / name).touch()
            for flags in (["--case", "Handoff"], ["--case", "PriorCommand"], ["--case", ".*"], ["--case", "Chat", "--case", "Chat"]):
                with patch.object(runner, "postgres") as database, self.assertRaises(SystemExit):
                    self.dispatch("compose-db", "--site", str(site), *flags)
                database.assert_not_called()
            with self.assertRaises(SystemExit):
                self.dispatch("db", "--case", "Chat")

    def test_only_selected_test_uses_release_path(self):
        with tempfile.TemporaryDirectory() as root:
            site = Path(root) / "web-switch" / "run-test" / "split"
            site.mkdir(parents=True)
            for name in ("index.html", "compose.html", "dnd-worker.js"):
                (site / name).touch()
            with patch.object(runner, "postgres", return_value=contextlib.nullcontext({})), patch.object(runner, "run_browser_db") as run:
                self.assertEqual(self.dispatch("compose-db", "--site", str(site)), 0)
                run.assert_called_once()
                groups = [
                    name
                    for file in (runner.ROOT / "internal/web").glob("*_test.go")
                    for name in re.findall(r"^func TestCompose(\w+)Postgres\(", file.read_text(encoding="utf-8"), re.M)
                ]
                self.assertIn("Snapshots", groups)
                self.assertIn("Catalogue", groups)
                self.assertCountEqual(runner.COMPOSE_CASES, groups)
                pattern = "^TestCompose(" + "|".join(runner.COMPOSE_CASES) + ")Postgres$"
                self.assertEqual(run.call_args.args[0], ["go", "test", "-count=1", "-json", "-timeout", "20m", "-run", pattern, "./internal/web"])
                self.assertEqual(run.call_args.kwargs["env"]["DND_COMPOSE_RELEASE"], str(site.resolve()))


if __name__ == "__main__":
    unittest.main()
