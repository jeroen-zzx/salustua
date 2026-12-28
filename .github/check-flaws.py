"""Looks up every library in the app at osv.dev. A known flaw in one of them stops the build.

Flaws in the build tools, which don't end up in the app, are only reported.
"""
import json
import pathlib
import re
import subprocess
import sys
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent


def stop(reason):
    """Ends the check, with the reason where GitHub shows it."""
    print("::error::" + reason.replace("%", "%25").replace("\r", "").replace("\n", "%0A"))
    sys.exit(1)


def libraries(*task):
    run = subprocess.run([ROOT / "gradlew", "-q", *task], cwd=ROOT, capture_output=True, text=True)
    if run.returncode:
        stop(f"Gradle failed on {' '.join(task)}: {(run.stderr or run.stdout)[-3000:]}")
    text = run.stdout
    found = set()
    for line in text.splitlines():
        # "group:name:1.0", "group:name:1.0 -> 1.2" or "group:name -> 1.2"
        match = re.search(r"--- ([\w.-]+):([\w.-]+)(?::(?:\{strictly )?([^\s:{}]+)\}?)?(?: -> ([^\s:]+))?", line)
        if match and (match[4] or match[3]):
            found.add((f"{match[1]}:{match[2]}", match[4] or match[3]))
    if len(found) < 10:
        stop(f"Only {len(found)} libraries found with {task}: this check no longer works")
    return sorted(found)


def flaws(found):
    queries = [{"package": {"ecosystem": "Maven", "name": name}, "version": version} for name, version in found]
    known = []
    for start in range(0, len(queries), 500):
        body = json.dumps({"queries": queries[start:start + 500]}).encode()
        request = urllib.request.Request("https://api.osv.dev/v1/querybatch", body, {"Content-Type": "application/json"})
        for attempt in range(4):
            try:
                with urllib.request.urlopen(request, timeout=30) as response:
                    results = json.load(response)["results"]
                break
            except OSError as error:
                if attempt == 3:
                    stop(f"osv.dev does not answer: {error}")
                time.sleep(5 * 2 ** attempt)
        for (name, version), result in zip(found[start:], results):
            known += [(flaw["id"], f"{name}:{version}") for flaw in result.get("vulns", [])]
    return known


accepted = {line.split("#")[0].strip() for line in (ROOT / ".github/accepted-flaws.txt").read_text().splitlines()}
app = libraries(":app:dependencies", "--configuration", "releaseRuntimeClasspath")
tools = libraries("buildEnvironment")
blocking = 0
for flaw, library in flaws(app):
    level = "warning" if flaw in accepted else "error"
    blocking += level == "error"
    print(f"::{level}::{library} in the app: https://osv.dev/vulnerability/{flaw}")
in_tools = flaws([library for library in tools if library not in app])
for flaw, library in in_tools:
    print(f"Build tool {library}: https://osv.dev/vulnerability/{flaw}")
print(f"{len(app)} libraries in the app, {blocking} flaws that stop the build; {len(tools)} build tools, {len(in_tools)} flaws")
sys.exit(1 if blocking else 0)
