#!/usr/bin/env python3
"""Prints every failed Android instrumentation test below a directory, with the first lines of its message."""

import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

MESSAGE_LINES = 12


def main(root: Path) -> None:
    reports = sorted(root.glob("**/outputs/androidTest-results/connected/**/*.xml"))
    if not reports:
        print("No instrumentation results: the tests did not start or did not finish.")
    for report in reports:
        try:
            suite = ElementTree.parse(report).getroot()
        except ElementTree.ParseError:
            print(f"{report.name} cannot be read")
            continue
        for test in suite.iter("testcase"):
            for problem in [*test.findall("failure"), *test.findall("error")]:
                print(f"FAILED {test.get('classname')}.{test.get('name')}")
                for line in (problem.text or "").strip().splitlines()[:MESSAGE_LINES]:
                    print(f"    {line.strip()}")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
