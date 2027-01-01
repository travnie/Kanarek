"""Regression fixtures for the offline Docbench UIAutomator selector."""

import importlib.util
import pathlib
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("tap-docbench.py")
SPEC = importlib.util.spec_from_file_location("tap_docbench", SCRIPT)
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class DocbenchSelectorTest(unittest.TestCase):
    def coordinates(self, nodes: str) -> tuple[int, int]:
        with tempfile.TemporaryDirectory() as directory:
            dump = pathlib.Path(directory) / "tools.xml"
            dump.write_text(f"<hierarchy>{nodes}</hierarchy>", encoding="utf-8")
            return MODULE.docbench_tap_coordinates(str(dump))

    def test_selects_tile_not_intro(self) -> None:
        self.assertEqual(
            self.coordinates(
                '<node text="Codebench, Docbench and Streambench are bundled" bounds="[10,10][100,50]"/>'
                '<node text="Files" bounds="[10,60][100,100]"/>'
                '<node text="Docbench" bounds="[10,140][100,200]"/>'
            ),
            (55, 170),
        )

    def test_merged_card_label(self) -> None:
        self.assertEqual(
            self.coordinates('<node text="Docbench, PDF tools, Offline" bounds="[10,100][90,180]"/>'),
            (50, 140),
        )

    def test_missing_tile_requires_scroll(self) -> None:
        with self.assertRaises(ValueError):
            self.coordinates('<node text="Codebench, Docbench and Streambench" bounds="[10,10][100,50]"/>')


if __name__ == "__main__":
    unittest.main()
