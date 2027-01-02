"""Regression fixtures for the Tools UIAutomator selector."""

import importlib.util
import pathlib
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("tap-tool.py")
SPEC = importlib.util.spec_from_file_location("tap_tool", SCRIPT)
assert SPEC and SPEC.loader
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class ToolSelectorTest(unittest.TestCase):
    def coordinates(self, nodes: str, label: str = "Codebench") -> tuple[int, int]:
        with tempfile.TemporaryDirectory() as directory:
            dump = pathlib.Path(directory) / "tools.xml"
            dump.write_text(f"<hierarchy>{nodes}</hierarchy>", encoding="utf-8")
            return MODULE.tool_tap_coordinates(str(dump), label)

    def test_selects_tile_not_intro(self) -> None:
        self.assertEqual(
            self.coordinates(
                '<node text="Inspect files locally. Codebench and Streambench are bundled" bounds="[10,10][100,50]"/>'
                '<node text="Files" bounds="[10,60][100,100]"/>'
                '<node text="Codebench" bounds="[10,140][100,200]"/>'
            ),
            (55, 170),
        )

    def test_merged_card_label(self) -> None:
        self.assertEqual(
            self.coordinates('<node text="Codebench, QR tools, Offline" bounds="[10,100][90,180]"/>'),
            (50, 140),
        )

    def test_native_files_tile(self) -> None:
        self.assertEqual(self.coordinates('<node text="Files, Inspect locally" bounds="[10,100][90,180]"/>', "Files"), (50, 140))

    def test_missing_tile_requires_scroll(self) -> None:
        with self.assertRaises(ValueError):
            self.coordinates('<node text="Inspect files locally. Codebench and Streambench" bounds="[10,10][100,50]"/>')


if __name__ == "__main__":
    unittest.main()
