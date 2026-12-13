# PrintBridge slicer service

Optional service that slices uploads for PrintBridge's server slicing ([docs](../docs/features/server-slicing.md)). It runs the [OrcaSlicer](https://github.com/OrcaSlicer/OrcaSlicer) command line behind a small HTTP API (`slicer_service.py`, Python standard library only). The backend decides what to slice with which printer and profiles; this service only runs OrcaSlicer and reads its output.

## API

| Method | Path | Result |
|---|---|---|
| GET | `/health` | `{status, orcaVersion}` |
| GET | `/printers` | printer models with their nozzles: `[{model, vendor, nozzles: [{diameter, machine, bed: {x, y, z}}]}]` |
| GET | `/profiles?printer=&nozzle=` | `{machine, processes, filaments}` compatible with that printer + nozzle |
| GET | `/process-settings?name=` | `{sparse_infill_density, wall_loops, enable_support}` of a process profile, `null` where the profile leaves it to OrcaSlicer's default (web slicer, #109) |
| POST | `/slice?…` | body: the model file. Query: `format` (`stl`/`3mf`), `printer`, `nozzle`, `plates` (`1,2,3`), `timeout` (seconds), optional `projectPrinter=1`, `process`, `filament`, `filamentSlots`, `filamentColors` (`#RRGGBB` per slot, comma-separated, empty for the profile's own; one copy of the filament profile per slot in that colour, #110), `overrides` (JSON: `sparse_infill_density`, `wall_loops`, `enable_support`), `arrange=1`, `gcode=1`. Returns `{printer, nozzle, machine, plates: [{index, grams, seconds, filaments: [{slot, type, color, grams}]} or {index, error}]}`; with `gcode=1` a ZIP of that JSON as `result.json` plus `plate_N.gcode` per sliced plate (#112) |

Errors: `400` invalid request or unknown profile, `413` file too large (`MAX_UPLOAD_MB`, default 200), `503` busy (one job at a time), `504` timed out.

Each plate is sliced in its own OrcaSlicer run, so a plate OrcaSlicer refuses (print-by-object clearance, wipe tower conflict, too big for the bed, …) only loses that plate.

## Image

- OrcaSlicer's Linux AppImage (pinned version and SHA-256 in the `Dockerfile`), unpacked, on `debian:trixie-slim` (it needs FFmpeg 7). x86_64 only.
- OrcaSlicer's system profiles as JSON from the same release tag (the AppImage only has them packed). At build time the service also writes every profile with its inherited settings merged into `resources/profiles/<vendor>/<kind>_full/`, where OrcaSlicer looks for a project's presets when the printer changes.
- GUI-only parts (printer error docs, translations, icons, fonts, Mesa GPU drivers, …) are removed: about 1.6 GB instead of 2.5 GB.
- Runs as a non-root user; one slicing job at a time.

To update OrcaSlicer: change `ORCA_VERSION` and `ORCA_SHA256` in the `Dockerfile`, rebuild, and check the samples still slice.

## Tests

```sh
python3 -m unittest -v
```

The tests use fake profiles and a fake OrcaSlicer run, so they don't need the image.

## Licence

- `slicer_service.py` is part of PrintBridge: GNU AGPL-3.0-or-later, see the [repository licence](../LICENSE).
- OrcaSlicer is licensed under the GNU AGPL-3.0 (version 3, as its README states). This service runs it as a separate program.
- The image passes OrcaSlicer's licence on and says what it changes:
  - `/opt/orca/LICENSE.txt`: OrcaSlicer's licence, from the same release tag.
  - `/opt/orca/NOTICE` (from [NOTICE](NOTICE)): the version, where its source is, and what the image changes (GUI-only files removed, merged `*_full` profiles generated).
  - Labels: `org.opencontainers.image.licenses="AGPL-3.0-or-later AND AGPL-3.0-only"` and `org.opencontainers.image.source`.
- Every PrintBridge release has OrcaSlicer's source archive for the pinned version attached, so the source is offered next to the image.

```sh
docker run --rm --entrypoint cat printbridge-slicer /opt/orca/NOTICE
```
