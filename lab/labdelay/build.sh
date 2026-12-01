#!/bin/bash
# Builds lab/jars/LabDelay.jar (lab only) against the plugin's own Maven classpath.
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE/../.."
CP=$(mvn -q -o dependency:build-classpath -Dmdep.outputFile=/dev/stdout)
OUT=$(mktemp -d)
"$(brew --prefix openjdk@25)/bin/javac" --release 21 -cp "$CP" -d "$OUT" "$HERE"/src/dev/pandascript/labdelay/LabDelay.java
cp "$HERE/plugin.yml" "$OUT/"
"$(brew --prefix openjdk@25)/bin/jar" cf "$HERE/../jars/LabDelay.jar" -C "$OUT" .
rm -rf "$OUT"
