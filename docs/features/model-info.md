# Model info and settings

Issue: #12, extended by #15 ([server slicing](server-slicing.md)) and #23 (one card per file, request totals). The 3D preview is #13. Choosing a Spoolman filament per colour is #11 ([Spoolman filaments](spoolman.md)); density from Spoolman is #72.

## What it does

- **Analysis:** every uploaded STL/3MF is read right after the upload, once its row is committed, and the result is stored with the file. The reading itself runs outside a database transaction; only looking the file up and saving the result use one (short) transaction each. If the file can't be read (odd or damaged, but it passed the [upload validation](print-requests.md#upload-validation-backend)), the upload still succeeds and the result is marked failed.
- **Model card** on the request detail page, for the requester and the admin, one per file. The cards are collapsible: the first is open, the others closed, and the header shows the file name, "× quantity", grams, time and the badges. Plate images load when a card is first opened.

  | | STL / plain 3MF (and other slicers' projects) | Bambu Studio / OrcaSlicer project |
  |---|---|---|
  | Dimensions | whole model | per plate (table) |
  | Plates | 1 | all plates, with names |
  | Volume | ✅ | ✅ (only what is on a plate) |
  | Filament grams | see below | see below, per plate |
  | Print time | when sliced | per plate and total, when sliced |
  | Filaments (colour + type) | when sliced by the server | per plate: when sliced, else from the object/part assignments |
  | "Too big for <printer>" | ✅ | ✅ per plate |

  - States: *Model details aren't available yet* (not analysed, see backfill) and *Couldn't read model details from this file* (failed).
- **Where the numbers come from**, per plate, in this order:
  1. [server slicing](server-slicing.md), when it sliced that plate;
  2. the slice data saved in the file: a project sliced in Bambu Studio / OrcaSlicer and then saved has `Metadata/slice_info.config` with the time, weight and filaments per plate (MakerWorld downloads usually aren't sliced);
  3. an estimate from the plate's volume: `~X g` = volume (cm³) × 1.24 g/cm³ (PLA) × 0.35. The density is the chosen Spoolman filament's for a one-colour plate or a whole-file choice, else PLA's 1.24 ([pricing](pricing.md), #72); the fill factor is fixed (`FilamentEstimate`). Estimates have no print time.
- **Totals:** the grams of all plates with objects added up, shown as exact, `(partly estimated)` or `(estimate)`. The total print time only shows when every plate has one.
- <a id="totals-of-a-request"></a>**Totals of a request** (#23), in the request's details card: every file's grams and print time times its quantity, added up. The grams are exact, `(partly estimated)` or `(estimate)` like a single file; files whose details aren't known yet (not analysed, unreadable) don't count, and the page says how many were left out. The time adds up the files that have one; while some don't (not sliced), it shows as `~… (partial time)`. [Links](print-requests.md#links) (#59) only count toward the copies; they mark the totals like a plate that couldn't be sliced: exact grams become `(partly estimated)` and the time `(partial time)`. [Declined items](admin-review.md#item-statuses) (#61) aren't counted at all.
- **Badges** in a card's header, visible when collapsed too: *Slicing…*, *Slicing failed* and *Too big for …*.
- **Fit check:** a plate (or the whole model) fits if X and Y fit as placed or turned 90°, and the height fits Z (0.01 mm slack for rounding). It is done when the request is shown, against the build plate of the printer the file was [sliced](server-slicing.md) for, else of the default printer, so changing a printer applies to existing requests. Without printers there is no check; the admin sees a hint linking to *Settings*.
- **Colour circles** are [filament pickers](spoolman.md) while colour selection from Spoolman is on (#11).
- **Settings** (`/admin/settings`, navbar *Settings*, admin only; one tab per card since #11): the printers you own, each with its build plate X/Y/Z in whole mm (1–2000), and a default printer. See [server slicing](server-slicing.md#settings-adminsettings).
- **Older uploads:** at startup the backend analyses all files that have no result yet, one at a time, in a background thread (`ModelInfoBackfill`, switch: `printbridge.model-info.backfill-on-start`). Failed files keep their failed result and are not retried. This also catches a file whose upload was cut short (backend stopped) between storing it and analysing it.
- Numbers follow the viewer's browser locale, like prices (#86): `120 × 80.5 × 40 mm`, `63.2 cm³`, `33.69 g`, `1,234 g` in an English (US) browser; `120 × 80,5 × 40 mm`, `33,69 g`, `1.234 g` in a Dutch one. The same goes for nozzle sizes (`0.4 mm`) and file sizes (`1.5 MB`, always 1 decimal). Times stay `2 h 5 min`. Examples elsewhere in the docs use the English (US) format.

## How files are read (`modelfile`)

- **STL:** binary or ASCII (same detection as the upload validation). STL has no unit; millimetres are assumed. Volume is the signed volume of the triangles, so it is only right for a closed mesh.
- **3MF:** the root model part (from `_rels/.rels`, else `3D/3dmodel.model`), objects (meshes, or components that point to objects in other parts as Bambu Studio does with `3D/Objects/*.model`) and the build items with their transforms. Units (`micron` … `meter`) are converted to mm.
- **Bambu Studio / OrcaSlicer** (detected by `Metadata/model_settings.config`):
  - plates and the object instances on them from `model_settings.config`; an instance is the n-th build item of that object;
  - modifier, negative and support parts are left out of size and volume;
  - filament slots from `Metadata/project_settings.config` (`filament_type`, `filament_colour`); slots with the same type and colour are listed once;
  - sliced data from `Metadata/slice_info.config` (`prediction` in seconds, `weight`, `<filament type color used_g>`).
  - Colour painting isn't read here: a painted object lists only its own filament until it is sliced (the slice result lists every filament used). The [3D preview](model-preview.md) and the web slicer's editor do show painting (#121).
- **Other slicers' projects** (PrusaSlicer, …) are read like a plain 3MF: geometry only, one plate. Server slicing handles them with the admin's profiles.
- Every plate also stores its own volume, for the per-plate estimate.
- Checked against real Bambu Studio files: three unsliced MakerWorld projects (2, 7 and 23 plates) and one sliced project (2 plates).

## Limits and safety

- A 3MF is a ZIP: everything read from it is counted, and the analysis stops above 1 GiB uncompressed (zip bombs) or 5 million vertices kept in memory (60 MB). XML is parsed streaming with DTDs and external entities disabled.
- A 3MF can place one mesh any number of times, with build items or with components inside components, so a file of a few hundred bytes can ask for billions of placements. Every placement is counted (the object's vertices plus 16), and the analysis stops above 50 million with "too detailed". Normal projects are far below that.
- The slicer metadata in a 3MF has its own limits on uncompressed size: 2 MB for `Metadata/project_settings.config` (JSON that is kept in memory; real ones are tens of kB) and 16 MB each for `Metadata/model_settings.config`, `Metadata/slice_info.config` and `_rels/.rels`. A larger part fails the analysis; for server slicing the project settings then count as absent.
- Components nested more than 8 deep (or in a cycle) and more than 500 plates are refused.
- Text and colours from the file are cleaned before storing: control characters removed, at most 100 characters, colours only as `#RRGGBB`.

## Data

- `model_info` (V4): one row per analysed file (`file_id` = `request_files.id`, `ON DELETE CASCADE`), `status` (`ANALYZED`/`FAILED`), `source` (`MESH`/`BAMBU`), `volume_mm3`, `plates` (JSONB: index, name, size, volume, sliced grams/time, filaments), `analyzed_at`. No row = not analysed yet (`PENDING` in the API). V5 emptied the table once so every file was analysed again with per-plate volumes.
- `printers` (V6): one row per owned printer with `build_plate_x/y/z` (mm); `app_settings.default_printer_id` points at the default printer. (V4 kept a single build plate on `app_settings`; V6 moved it.)

## Not included

[3D preview and plate images](model-preview.md) are #13; mesh repair/watertight check, object/triangle counts, a configurable fill factor, model stats in the request lists.
