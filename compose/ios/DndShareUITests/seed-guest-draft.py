#!/usr/bin/env python3
"""Prepare the guest draft for the UI test in a fresh simulator app container."""

import argparse
import base64
import json
from pathlib import Path
import subprocess
from uuid import UUID


def seed(simulator: UUID) -> None:
    container = Path(subprocess.check_output(
        ["xcrun", "simctl", "get_app_container", str(simulator), "ru.dndshare.preview", "data"],
        text=True,
    ).strip()).resolve(strict=True)
    if str(UUID(container.name)) != container.name.lower() or container.parent.parts[-4:] != (
        "data", "Containers", "Data", "Application"
    ):
        raise ValueError("Expected a simulator app data container")
    if UUID(container.parents[4].name) != simulator:
        raise ValueError("App container belongs to a different simulator")
    workspace = container / "Library" / "Application Support" / "workspace"
    if workspace.exists() and any(workspace.iterdir()):
        raise RuntimeError("The simulator already has DnD Share data. Use a fresh simulator.")
    workspace.mkdir(parents=True, exist_ok=True)
    key = base64.b64encode(b"guest:wizard:1").decode().replace("/", "_")
    draft = {
        "template": "DND5", "version": "2014", "editionId": 1, "step": 5,
        "name": "Native Scout", "method": "roll",
        "rolls": [[6, 6, 6, 2], [5, 4, 4, 1], [4, 4, 4, 1], [4, 4, 3, 1], [4, 3, 3, 1], [3, 3, 2, 1]],
        "assignments": {"DEX": 0, "WIS": 1, "CON": 2, "STR": 3, "INT": 4, "CHA": 5},
    }
    with (workspace / key).open("x", encoding="utf-8") as file:
        json.dump(draft, file)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("simulator", type=UUID)
    seed(parser.parse_args().simulator)
