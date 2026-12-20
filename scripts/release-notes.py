#!/usr/bin/env python3
"""Prints the README section of one version (argument: x.y.z) for the GitHub release notes."""
import re, sys, pathlib
ver = sys.argv[1]
keep = False
for line in (pathlib.Path(__file__).resolve().parent.parent / "README.md").read_text(encoding="utf-8").splitlines():
    if re.match(r"^#{1,6} ", line):
        keep = line.strip() == "### " + ver
        continue
    if keep:
        print(line)
