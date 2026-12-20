#!/usr/bin/env python3
"""Writes android/app/src/main/assets/changelog.md from the '### x.y.z' sections of README.md.
The app ships it so the Updates window can show what changed in every version up to the installed one.
cmd/pixcheck TestChangelogAssetMatchesReadme fails when it is out of date; the release workflow uses the same sections as release notes."""
import re, sys, pathlib
root = pathlib.Path(__file__).resolve().parent.parent
out = []
keep = False
for line in (root / "README.md").read_text(encoding="utf-8").splitlines():
    if re.match(r"^#{1,6} ", line):
        keep = re.match(r"^### \d+\.\d+(\.\d+)?\s*$", line) is not None
    if keep:
        out.append(line)
text = "\n".join(out).rstrip("\n") + "\n"
(root / "android/app/src/main/assets/changelog.md").write_text(text, encoding="utf-8")
print("changelog.md:", sum(1 for l in out if l.startswith("### ")), "versions")
