#!/usr/bin/env bash
# Builds the epicEFi log field auto-selector TunerStudio plugin jar.
#   1. Generates resources/logfields.tsv from the firmware's data_logs.ini (var, label),
#      or reuses the committed resources/logfields.tsv when DATA_LOGS is not available.
#   2. Compiles against the API classes in the installed TunerStudio plugin jar.
#   3. Packages build/epicefi_ts_plugin_log_field_auto_selector.jar with the ApplicationPlugin manifest entry.
# Install: copy the jar into TunerStudio's plugins folder and restart TunerStudio.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
DATA_LOGS="${DATA_LOGS:-$HERE/../epicefi_fw/firmware/console/binary/generated/data_logs.ini}"
API_JAR="${API_JAR:-/mnt/c/Users/tmbryhn/.efiAnalytics/TunerStudio/plugins/epicefi_ts_plugin_launcher.jar}"
BUILD="$HERE/build"
CLASSES="$BUILD/classes"

rm -rf "$BUILD"
mkdir -p "$CLASSES" "$HERE/resources"

if [ -f "$DATA_LOGS" ]; then
  grep '^entry' "$DATA_LOGS" \
    | sed -E 's/^entry[[:space:]]*=[[:space:]]*([^,]+),[[:space:]]*"([^"]*)".*/\1\t\2/' \
    > "$HERE/resources/logfields.tsv"
  echo "fields: $(wc -l < "$HERE/resources/logfields.tsv") (generated from $DATA_LOGS)"
elif [ -f "$HERE/resources/logfields.tsv" ]; then
  echo "fields: $(wc -l < "$HERE/resources/logfields.tsv") (using existing resources/logfields.tsv; set DATA_LOGS to regenerate)"
else
  echo "ERROR: DATA_LOGS not found ($DATA_LOGS) and no resources/logfields.tsv present." >&2
  echo "Set DATA_LOGS to the firmware's generated data_logs.ini path." >&2
  exit 1
fi

if [ ! -f "$API_JAR" ]; then
  echo "ERROR: TunerStudio plugin API jar not found: $API_JAR" >&2
  echo "Set API_JAR to your TunerStudio plugin jar (e.g. epicefi_ts_plugin_launcher.jar from your TS plugins folder)." >&2
  exit 1
fi

API_DIR="$BUILD/api"
mkdir -p "$API_DIR"
python3 - "$API_JAR" "$API_DIR" <<'PY'
import sys, zipfile
z = zipfile.ZipFile(sys.argv[1])
for n in z.namelist():
    if n.startswith('com/efiAnalytics/plugin/'):
        z.extract(n, sys.argv[2])
PY

# --release 8: TunerStudio runs on Java 8 and rejects class files newer than version 52.
javac --release 8 -encoding UTF-8 -Xlint:-options -cp "$API_DIR" -d "$CLASSES" \
  "$HERE"/src/com/epicefi/logprofile/*.java

cp "$HERE/resources/logfields.tsv" "$HERE/resources/feature_rules.tsv" "$HERE/resources/debug_fields.txt" "$HERE/resources/field_classes.tsv" "$HERE/resources/apply_log_profile.bat" "$CLASSES/"
printf 'Manifest-Version: 1.0\nApplicationPlugin: com.epicefi.logprofile.LogProfilePlugin\n' > "$BUILD/MANIFEST.MF"
(cd "$CLASSES" && jar cfm "$BUILD/epicefi_ts_plugin_log_field_auto_selector.jar" "$BUILD/MANIFEST.MF" .)
echo "built $BUILD/epicefi_ts_plugin_log_field_auto_selector.jar"
