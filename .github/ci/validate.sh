#!/usr/bin/env bash
set -euo pipefail
./gradlew --no-daemon --max-workers=2 -Dorg.gradle.java.home="$JAVA_HOME" build
python3 - <<'PY'
import json, pathlib, zipfile
jars = [p for p in pathlib.Path("build/libs").glob("*.jar") if not p.name.endswith(("-sources.jar", "-javadoc.jar", "-dev.jar"))]
assert jars, "Missing packaged mod"
for p in jars:
    with zipfile.ZipFile(p) as jar:
        assert jar.testzip() is None, "Damaged JAR"
        info = json.loads(jar.read("fabric.mod.json"))
        assert info["id"] and info["version"] and "$" not in info["version"]
        entries = [entry for group in info["entrypoints"].values() for entry in group]
        assert entries, "No entry points"
        for entry in entries:
            name = entry if isinstance(entry, str) else entry["value"]
            path = name.split("::")[0].replace(".", "/") + ".class"
            assert path in jar.namelist(), f"Missing {path}"
        print(f"Verified {p} and {len(entries)} entry points")
PY
