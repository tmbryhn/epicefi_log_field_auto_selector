# epicEFi log field auto-selector

A TunerStudio plugin for [epicEFI](https://github.com/epicEFI) that generates a Data Log Profile exclusion list for the current tune (`CurrentTune.msq`).

It scans the tune and excludes log fields that are not applicable to the current setup (unused features, unconfigured analog inputs/pins, debug/bench fields, etc.) so the Data Log Profile Editor is easier to manage on simple street setups.

## Install

1. Download `epicefi_ts_plugin_log_field_auto_selector.jar` from the GitHub Releases page (or build it yourself).
2. Copy the jar to your TunerStudio plugins folder:
   - Windows: `C:\Users\<you>\.efiAnalytics\TunerStudio\plugins\`
3. Restart TunerStudio.
4. Open the **epicEFi log field auto-selector** tab.

To update, replace the old jar in the plugins folder and restart TunerStudio.

## Use

1. Open your TS project and make sure `CurrentTune.msq` is up to date (Save tune in TS if needed).
2. In the plugin, confirm the **Project** label points at the right project.
3. Select (or add) a Data Log Profile.
4. Click **Generate Excluded Fields list**.
5. Click **Apply to profile**.
6. When the watcher window appears, close TunerStudio. The script applies the profile changes and then tries to relaunch TunerStudio.

Notes:
- TunerStudio plugin API does not expose the currently open project path. The plugin auto-detects from TS `recentlyOpenedProject_*` in `~/.efiAnalytics/tsUser.properties`, so if you switched projects without restarting TS, use the `...` button to pick the correct `projectCfg` folder.
- The apply script modifies `projectCfg/project.properties` (creates a timestamped backup and cleans old pending/backup junk files).

## Build

Requirements:
- Linux/WSL/macOS shell (`bash`)
- Java JDK with `javac` and `jar` (`--release 8` support)
- Python 3
- A local TunerStudio plugin API jar containing `com/efiAnalytics/plugin/*` classes (from your TS install; not redistributed)

Build:

```bash
cd epicefi_log_field_auto_selector
./build.sh
```

Output:
- `build/epicefi_ts_plugin_log_field_auto_selector.jar`

Optional environment overrides:

```bash
# Path to TunerStudio plugin jar that contains com/efiAnalytics/plugin/* API classes
export API_JAR="/path/to/epicefi_ts_plugin_launcher.jar"

# Optional: regenerate resources/logfields.tsv from firmware-generated data_logs.ini
export DATA_LOGS="/path/to/epicefi_fw/firmware/console/binary/generated/data_logs.ini"

./build.sh
```

If `DATA_LOGS` is not available, `build.sh` reuses the committed `resources/logfields.tsv`.

Run tests:

```bash
./test.sh
```

## Repository contents

- `src/` - plugin source
- `resources/` - field/rule tables bundled into the jar
- `apply_log_profile.bat` - Windows watcher/apply script (also bundled; copied into project `projectCfg` on Apply)
- `build.sh` / `test.sh` - build and test scripts
- `FIELD_CLASSES.md` - field classification notes

## License

MIT (see `LICENSE`).
