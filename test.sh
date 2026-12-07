#!/usr/bin/env bash
# Runs the epicEFi log field auto-selector tests without TunerStudio.
#   ./test.sh                      # synthetic tunes + temp files only
#   ./test.sh "/path/to/project.properties"   # also checks a copy of a real project file
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
cd "$HERE"
[ -f resources/logfields.tsv ] || ./build.sh >/dev/null

OUT="$HERE/build/test-classes"
rm -rf "$OUT"
mkdir -p "$OUT"
API_JAR="${API_JAR:-/mnt/c/Users/tmbryhn/.efiAnalytics/TunerStudio/plugins/epicefi_ts_plugin_launcher.jar}"
API_DIR="$HERE/build/api"
mkdir -p "$API_DIR"
python3 -c "
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
[z.extract(n, sys.argv[2]) for n in z.namelist() if n.startswith('com/efiAnalytics/plugin/')]
" "$API_JAR" "$API_DIR"

javac --release 8 -encoding UTF-8 -Xlint:-options -cp "$API_DIR" -d "$OUT" \
  src/com/epicefi/logprofile/ExclusionRules.java \
  src/com/epicefi/logprofile/ProjectProfileWriter.java \
  test/com/epicefi/logprofile/LogProfileTests.java

java -cp "$OUT" com.epicefi.logprofile.LogProfileTests resources/logfields.tsv "$@"
