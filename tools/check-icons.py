#!/usr/bin/env python3
"""
Every icon of the page and the project page is what tools/make-icons.py makes.

Nothing else in the repo looks at these pictures, so one changed by hand, or left behind
when the duck changed, would show only on somebody's Home Screen. Pixels are compared
and not bytes: two versions of Pillow pack the same picture differently.

    python3 tools/check-icons.py
"""

import os
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import importlib.util

_spec = importlib.util.spec_from_file_location(
    "make_icons", os.path.join(os.path.dirname(os.path.abspath(__file__)), "make-icons.py")
)
make_icons = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(make_icons)

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")


def main():
    problems = []
    for path, expected in make_icons.generate().items():
        full = os.path.join(ROOT, path)
        if not os.path.exists(full):
            problems.append(f"{path}: missing — run tools/make-icons.py")
            continue
        committed = Image.open(full)
        committed.load()
        if committed.size != expected.size:
            problems.append(f"{path}: {committed.size}, expected {expected.size}")
        elif committed.convert(expected.mode).tobytes() != expected.tobytes():
            problems.append(f"{path}: differs from the source — run tools/make-icons.py")
        else:
            print("ok  ", path)

    if problems:
        print("\nThe committed icons are not what the source produces:\n")
        for problem in problems:
            print("  ", problem)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
