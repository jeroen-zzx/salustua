"""Stops the build when a file in the repository looks like a key, a password or something personal.

This comes after the fact: what was pushed has been seen. It keeps such a thing out of a release and makes it noticed.
"""
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
FILES = re.compile(r"\.(jks|keystore|p12|pfx|pem|key|gpx|tcx|fit)$|(^|/)(local\.properties|\.env)$", re.I)
TEXTS = {
    "a private key": r"-----BEGIN [A-Z ]*PRIVATE KEY",
    "a GitHub token": r"\b(gh[pousr]_\w{30,}|github_pat_\w{30,})",
    "a Google API key": r"\bAIza[\w-]{35}",
    "an AWS key": r"\bAKIA[0-9A-Z]{16}\b",
    "a Slack token": r"\bxox[abprs]-[\w-]{10,}",
    "a password": r"(?i)\b\w*(password|passwd|secret|token)\w*\s*[=:]\s*[\"'][^\"'${}\s]{6,}[\"']",
    "a Bluetooth address": r"(?<![0-9A-Fa-f:])([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}(?![0-9A-Fa-f:])",
    "an email address": r"[\w.+-]+@(?!users\.noreply\.github\.com|github\.com)[\w-]+(\.[\w-]+)*\.(com|net|org|nl|eu|io|de|be)\b",
}

names = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, capture_output=True, text=True, check=True).stdout
found = 0
for name in filter(None, names.split("\0")):
    if FILES.search(name):
        print(f"::error file={name}::This kind of file does not belong here")
        found += 1
    if name.startswith("third_party/") or name == "LICENSE":
        continue
    data = (ROOT / name).read_bytes()
    if b"\0" in data:
        continue
    for number, line in enumerate(data.decode(errors="replace").splitlines(), 1):
        for what, pattern in TEXTS.items():
            if re.search(pattern, line):
                # Without the line itself: the log is public too.
                print(f"::error file={name},line={number}::This looks like {what}")
                found += 1
print(f"{found} things that look private")
sys.exit(1 if found else 0)
