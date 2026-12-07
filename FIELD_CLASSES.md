# Log field classes

`resources/field_classes.tsv` assigns every field in `logfields.tsv` (2479) to one class.
Generated from name and label rules (`/tmp/opencode/classify/classify.py`); not yet used by the plugin.

| Class | Count | Meaning |
|---|---|---|
| OPERATION | 1265 | Live engine, sensor, actuator and diagnostic state while running or testing |
| SETUP | 742 | Depends on fitted hardware or enabled features (CAN, wideband, TCU, ALS, launch, Lua, user outputs, EGT, etc.) |
| TUNING | 208 | Tune-related outputs: PID terms, blend tables, trims, VVT targets |
| CALIBRATION | 67 | Raw sensor readings used when calibrating inputs |
| DEBUG | 159 | Firmware and bench internals never used to tune or set up an engine |
| REVIEW | 38 | Undetermined (unlabelled `u_*` bits and `u_o_c_*` values) |

Rules that matter:
- Trigger-logger and sync fields are never DEBUG (`trg*`, `trigger*`, `vvt*Sync`, cam counters).
- ETB error counters stay OPERATION (used during ETB setup).
- Wideband 3-8 raw AFR is SETUP so it follows the per-channel enable.
- PID status reset counters are DEBUG; move them to TUNING if you want them kept with PID tuning.

## How the plugin uses this file

- **Exclude debugging fields** box: excludes every field whose class is DEBUG, plus the patterns in `debug_fields.txt`.
- **Exclude unreviewed fields** box (default on): excludes every field whose class is REVIEW.
- Fields not listed in this file have no class and are never excluded by these boxes.

## Adding new fields

Add a line to `resources/field_classes.tsv`: field name, label, class (OPERATION, SETUP, TUNING, CALIBRATION, DEBUG or REVIEW), tab separated. Rebuild the jar with `build.sh` and copy it to the TunerStudio plugins folder.

Open: resolve the 38 REVIEW names by moving them to a class.
