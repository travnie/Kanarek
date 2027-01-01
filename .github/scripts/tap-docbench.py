#!/usr/bin/env python3
"""Tap the Docbench tile, not the Tools introduction, from UIAutomator."""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


def bounds(node: ET.Element) -> tuple[int, int, int, int]:
    values = tuple(int(value) for value in re.findall(r"\d+", node.get("bounds", "")))
    if len(values) != 4 or values[0] >= values[2] or values[1] >= values[3]:
        raise ValueError("invalid or empty target bounds")
    return values


def docbench_tap_coordinates(xml_path: str) -> tuple[int, int]:
    root = ET.parse(xml_path).getroot()
    for node in root.iter("node"):
        # Compose may merge card semantics into newline- or comma-separated text.
        # The introduction mentions Docbench but never starts with its tile label.
        labels = [node.get("text", ""), node.get("content-desc", "")]
        if not any(re.match(r"^Docbench(?:$|[\n,])", label) for label in labels):
            continue
        try:
            left, top, right, bottom = bounds(node)
            return (left + right) // 2, (top + bottom) // 2
        except ValueError:
            continue
    raise ValueError("Docbench tile not visible")


def refresh_dump(xml_path: str) -> None:
    for _ in range(3):
        result = subprocess.run(
            ["adb", "shell", "uiautomator", "dump", "/sdcard/tools-ui.xml"],
            capture_output=True, text=True, check=False,
        )
        if result.returncode == 0 and "dumped" in result.stdout:
            subprocess.run(["adb", "pull", "/sdcard/tools-ui.xml", xml_path], check=True)
            return
        time.sleep(2)
    raise RuntimeError("could not refresh Tools UI dump")


def tap_docbench(xml_path: str) -> None:
    # The new native Files card can push Docbench below the viewport.
    for attempt in range(4):
        try:
            x, y = docbench_tap_coordinates(xml_path)
            subprocess.run(["adb", "shell", "input", "tap", str(x), str(y)], check=True)
            return
        except ValueError:
            if attempt == 3:
                raise
            root = ET.parse(xml_path).getroot()
            left, top, right, bottom = bounds(next(root.iter("node")))
            x = str((left + right) // 2)
            height = bottom - top
            subprocess.run(
                ["adb", "shell", "input", "swipe", x, str(top + height * 3 // 4),
                 x, str(top + height // 4), "400"],
                check=True,
            )
            time.sleep(1)
            refresh_dump(xml_path)


if __name__ == "__main__":
    tap_docbench(sys.argv[1])
