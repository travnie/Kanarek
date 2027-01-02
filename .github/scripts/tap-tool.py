#!/usr/bin/env python3
"""Tap a named Tools tile, not the introduction, from UIAutomator."""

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


def tool_tap_coordinates(xml_path: str, label: str) -> tuple[int, int]:
    root = ET.parse(xml_path).getroot()
    for node in root.iter("node"):
        # Compose may merge card semantics into newline- or comma-separated text.
        # Intro copy does not start with the tile label.
        labels = [node.get("text", ""), node.get("content-desc", "")]
        if not any(re.match(rf"^{re.escape(label)}(?:$|[\n,])", node_label) for node_label in labels):
            continue
        try:
            left, top, right, bottom = bounds(node)
            return (left + right) // 2, (top + bottom) // 2
        except ValueError:
            continue
    raise ValueError(f"{label} tile not visible")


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


def tap_tool(xml_path: str, label: str) -> None:
    # A tile may be below the viewport.
    for attempt in range(4):
        try:
            x, y = tool_tap_coordinates(xml_path, label)
            subprocess.run(["adb", "shell", "input", "tap", str(x), str(y)], check=True)
            return
        except ValueError:
            if attempt == 3:
                raise
            root = ET.parse(xml_path).getroot()
            try:
                left, top, right, bottom = bounds(next(root.iter("node")))
            except (StopIteration, ValueError):
                refresh_dump(xml_path)
                continue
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
    tap_tool(sys.argv[1], sys.argv[2])
