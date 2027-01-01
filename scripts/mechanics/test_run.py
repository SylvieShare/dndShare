import json
from pathlib import Path
import tempfile
import unittest

from run import COMPOSE_SOURCES, ROOT, compose_filters


class ComposeMechanicsProfile(unittest.TestCase):
    def test_checked_in_profile_uses_each_owning_gradle_task(self):
        manifest = Path(__file__).with_name("suites.json")
        suites = json.loads(manifest.read_text(encoding="utf-8"))
        args = compose_filters(ROOT / "compose", suites)
        self.assertEqual(len([arg for arg in args if arg in COMPOSE_SOURCES]), 3)
        self.assertIn("ru.dndshare.client.CharacterRuleParityTest", args)
        self.assertIn("ru.dndshare.preview.WeaponVisualModelTest", args)
        self.assertIn("ru.dndshare.data.SpellCommandTest", args)
        self.assertEqual(args.count("ru.dndshare.client.CharacterRuleParityTest"), 1)

    def test_rejects_missing_sources_wrong_tasks_and_patterns(self):
        with tempfile.TemporaryDirectory() as root:
            compose = Path(root)
            source = compose / "rules/src/jvmTest/kotlin/ru/example/ExampleTest.kt"
            source.parent.mkdir(parents=True)
            source.touch()
            task = ":rules:jvmTest"
            valid = {"compose": {task: ["ru.example.ExampleTest"]}}
            self.assertEqual(compose_filters(compose, [valid, valid]), [task, "--tests", "ru.example.ExampleTest"])
            for bad_task, bad_name in [
                (":androidApp:testDebugUnitTest", "ru.example.ExampleTest"),
                (":shared:testAndroidHostTest", "ru.example.ExampleTest"),
                (task, "ru.example.MissingTest"),
                (task, "ru.example.*"),
            ]:
                with self.subTest(task=bad_task, name=bad_name), self.assertRaises(ValueError):
                    compose_filters(compose, [{"compose": {bad_task: [bad_name]}}])


if __name__ == "__main__":
    unittest.main()
