# Web slicer

Issues: #105 (parent), #108 (this part: setting, Slicer page, drafts and editor). Slicing from the editor (#109), filament slots (#110), *Send to PrintBridge* (#111) and saving G-code (#112) follow; until then edits are not stored anywhere.

An editor in the browser to place, rotate and scale the objects of a model and to arrange its plates, built on the [3D preview](model-preview.md). Slicing will go through the [server slicer](server-slicing.md) (OrcaSlicer), so the web slicer needs it.

## Who can use it

- **Setting** (Settings → *Slicing*): **Web slicer**: *Off* (default), *Admins only*, *Admins and users*. Anything but *Off* can only be saved while *Slice uploads on the server* is on (`400` "Switch server slicing on before the web slicer").
- **Available** = server slicing on and the setting includes the user's role. Switching server slicing off makes it unavailable for everyone; the saved value stays.
- While it isn't available there is no *Slicer* link in the navbar and no *Open in slicer* button, `/slicer` sends the user to the start page, and the API answers `403`. The editor code (and Three.js) is only downloaded when a slicer page is opened.
- The navbar asks whether it is available after login, and the settings page asks again after saving the slicing settings.

## Slicer page (`/slicer`)

- **Open a model:** one STL or 3MF. It is checked like a request upload (extension, size, real STL/3MF) and stored as a **draft** of that user; then the editor opens.
- **Your drafts:** name, size, when it was opened and when it will be deleted, with **Open** and **Close** (deletes the draft and its file). Newest first.
- At most **3 drafts** per user; a 4th gives "You can have at most 3 drafts open. Close a draft first" (`409`), and the file input is disabled while 3 are open.
- Drafts are deleted **24 hours** after they were opened (hourly cleanup), and with their user. Closing works while the web slicer is off too.
- A draft is a file only: edits in the editor are not saved with it. Reopening a draft starts from the file's own layout.

## Open in slicer

On a file's Model card (request detail page), for everyone who may see the request, while the web slicer is available and the file could be analysed. It opens the editor on the request file itself (`/slicer/requests/{id}/files/{fileId}`); nothing is copied. Links have no Model card, so no button.

## Editor

- **Bed:** a draft is shown on the default printer's bed; a request file on the bed its preview uses (the printer it was sliced for, else the default printer). Objects are placed like in the preview: Bambu Studio / OrcaSlicer plates each on their own bed, everything else centred. Once the slice settings are loaded the bed is the chosen printer's (see [Slicing](#slicing)).
- **Plates:** plate buttons as in the preview, with a "!" when something on that plate sticks out of the bed. **+ Plate** adds an empty plate at the end. The *Plate* card renames the plate on screen (empty = no name) and removes it: only an empty plate, and never the last one; the plates after it move up one number.
- **Objects on this plate:** listed by name (from the project, else "Object N"); click one in the list or in the 3D view to select it, click empty space to deselect.
- **Selected object:**
  - **Position (mm):** X and Y of the object's centre on the bed. Dragging the arrows in the 3D view does the same (only along the bed: objects always rest on the bed).
  - **Rotation (°):** X, Y and Z, on top of how the file had it, kept between −180 and 180.
  - **Scale (%)** per axis and **Size (mm)** per axis. With **Uniform** on, changing one axis scales all three in proportion. 1–10 000 %.
  - **Move to plate:** the object goes to another plate at the same place on the bed, and that plate is shown.
- **Toolbar:**
  - **Arrange:** places the objects of the plate on screen in rows, the deepest first, 5 mm apart, and centres them on the bed. What doesn't fit stays outside the bed (and is marked).
  - **Lay flat:** then click a face of an object; the object turns so that face lies on the bed. The mode ends after one face.
  - **Reset object:** puts the selected object back where the file had it.
- **Outside the bed:** an object that sticks out of the bed or is higher than the build height is drawn orange, marked *Outside the bed* in the list and warned about in its card. Without printers there is no bed and nothing is outside.
- **Leaving** the editor with edits asks "Leave the slicer? Your changes to the layout are not saved." (a reload or closing the tab doesn't ask).
- Inputs accept a comma as decimal point; anything that isn't a number is ignored.

## Slicing

Issue #109. Left of the 3D view on wide screens (the editor page is wider than other pages), below it on narrower ones; for everyone who may use the editor.

- **Slice settings:** the same choices as the admin's *Re-slice with…* (see [server slicing](server-slicing.md#re-slice-with)), limited to the owned printers that are set up: printer, nozzle (the owned ones), process profile (or *Project's own settings* for a project on the printer and nozzle it was made for), filament profile (type to search; or *Project's filaments* for a project). It starts where *Re-slice with…* starts: a request file's last custom choice, else what the planner would pick.
- **Infill (%), Walls, Supports:** always sent with the slice. A Bambu Studio / OrcaSlicer project starts from the designer's values (from its `project_settings.config`), other files from the chosen process profile (asked from the slicer); where a profile leaves a value to OrcaSlicer's default the field starts at 15 %, 2 walls, no supports. Infill and walls are whole numbers 0–100.
- **Changing the printer** keeps each plate's layout: the plate's objects move together so the middle of all of them is the middle of the new bed. What doesn't fit is marked *Outside the bed*; slicing never re-arranges. The printer the settings start with moves the plates too if its bed differs from the one shown, without counting as an edit.
- **Slice** sends the plates and every object exactly as they are on screen (also objects outside the bed; OrcaSlicer then refuses that plate) and shows **Slice result**:
  - *Waiting for slicer…* while queued, *Slicing…* while running (the page asks every 2 seconds).
  - Per plate: weight, print time and the filament colours, or why OrcaSlicer refused the plate. Empty plates are left out. The total and, with an automatic price, *~ price (estimate, one copy)* (*partial estimate* when some filament had no grams or price).
  - **Edited since slicing** once the arrangement or a setting changes after the slice was asked for.
  - A failed slice shows its reason (slicer unreachable, timed out, *Replaced by a newer slice*, *Server slicing was switched off*).
- **One slice per user:** a new slice replaces the user's slice that is still waiting; a running one finishes. Editor slices go before the uploads' queue and use the same single slicer. At most 20 slices a minute per user. A result is kept for an hour.
- **What is sliced:** the file is rewritten to a 3MF with the new layout (a temporary file, deleted after slicing):
  - A Bambu Studio / OrcaSlicer project keeps everything of its own (settings, filaments, object settings, painting); only the build items' transforms and the plates in `model_settings.config` change. Objects not on any plate are left out; old G-code and slice info are dropped. With *Project's own settings* the infill, walls and supports are written into its `project_settings.config`; otherwise they go to the slicer as overrides.
  - An STL or another 3MF becomes a new OrcaSlicer project: one object per build item with its meshes, and the plates.
  - Plates are placed the way OrcaSlicer finds them (plate N at a fixed offset next to plate 1, 1.2 × the bed apart, in a square grid), so the slicer puts each object on the plate it is on in the editor.

## Limits and errors

| Case | What the user sees |
|---|---|
| More placed triangles than the preview allows (`printbridge.preview.max-triangles`, 2 million) | "This model is too detailed for the slicer" |
| A file the model reader refuses (no geometry, broken) | "This file can't be opened in the slicer" |
| A draft of someone else, or a request the user can't see | `404` |
| Slicing: a printer that isn't owned or set up, a nozzle it doesn't own, a profile the slicer doesn't know, a missing infill/walls/supports, a plate listed twice, an object on a plate that doesn't exist or with an invalid place | `400` with the reason, under *Slice result* |
| Slicing: more than 20 slices a minute | `429` |
| Slicing: the slicer can't be reached to check the profiles | `503` |
| No WebGL, or the 3D code can't be downloaded | "Your browser can't show 3D (WebGL is off or not supported)." |

*Open in slicer* is shown for every analysed file; a model over the limit shows the message above in the editor.

## How it works

- **Scene:** `EditorSceneReader` (backend, `modelfile`) reads a file like `PreviewMeshReader`, but per object: one object per 3MF build item (an STL is one object), its parts in the object's own coordinates (components applied, the build item's transform not), and a `placement` (the build item's transform, moved onto the bed). Bambu Studio / OrcaSlicer object names are read from `model_settings.config`. `SceneEncoder` writes it in the preview's binary layout with magic `PBS1` (see [API](../api.md#web-slicer-logged-in)).
- **Editor maths** (`editor-model.ts`): the file's rotation and scale stay in a fixed `base` matrix per object (centred on the object's box); the user's edits are a position (x, y), a rotation and a scale on top of that. The height is always worked out so the lowest point is on the bed. `buildItem` keeps track of which item of the file an object is, so #109/#111 can write the edits back.
- **3D view** (`editor-canvas.ts`): Three.js with orbit controls and a move handle (`TransformControls`, x and y only); it only renders when something changes. Clicks are told apart from drags by distance.
- **Drafts:** `slicer_drafts` table, files under `STORAGE_PATH/drafts/<user id>/`; `DraftCleanup` (Quarkus scheduler, hourly) removes expired ones.

- **Editor slices** (#109): kept in memory only (`EditorSliceStore`), never in the database. `PrioritySliceQueue` holds them and `SliceWorker` takes them before the `slice_results` queue. `ProjectFileWriter` writes the layout: `BambuProjectRewriter` streams a project's zip and rewrites the root model (StAX) and `model_settings.config` (DOM); `NewProjectWriter` writes a new project. `DraftCleanup` also forgets results older than an hour.

## Data

- `app_settings.web_slicer_access` (V20): `OFF`, `ADMINS` or `EVERYONE`.
- `slicer_drafts` (V20): `owner_id` (`ON DELETE CASCADE` from users), `original_filename`, `storage_path`, `file_type`, `size_bytes`, `created_at`.

## Not included (in #108–#109)

Filament slots and Spoolman in the editor (#110), *Send to PrintBridge* (#111), saving G-code (#112). Slicing with the editor's arrangement is #109 (above); the slice result is not stored. Out of #105 entirely: duplicating or deleting objects, several files in one scene, a layer/G-code preview, touch-optimised controls, multi-colour painting, sending to a printer, undo.
