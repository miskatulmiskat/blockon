#!/usr/bin/env python3
"""Print the tap centre (x y) of the first UI node whose text matches.

Usage: tap_text.py <ui-dump.xml> <exact text>
Exits 1 when the text is not on screen, so the caller can carry on.
"""
import re
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    dump_path, wanted = sys.argv[1], sys.argv[2]
    root = ET.parse(dump_path).getroot()
    for node in root.iter("node"):
        if node.get("text", "") == wanted:
            match = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
            if match:
                x1, y1, x2, y2 = (int(v) for v in match.groups())
                print(f"{(x1 + x2) // 2} {(y1 + y2) // 2}")
                return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
