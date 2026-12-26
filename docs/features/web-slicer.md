# Web slicer

Issues: #105 (parent), #108 (setting, Slicer page, drafts and editor), #109 (slicing from the editor), #110 (filament slots), #111 (*Send to PrintBridge*), #112 (saving G-code), #113 (G-code preview), #121 (colour painting shown).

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
- **Plates:** plate buttons as in the preview, with a "!" when something on that plate sticks out of the bed. **+ Plate** adds an empty plate at the end. The plate on screen has a pencil and a bin next to its button: the pencil turns the button into a name field (Enter or clicking elsewhere keeps the name, Escape cancels, empty = no name); the bin removes the plate, only an empty one and never the last one; the plates after it move up one number.
- **Objects on this plate:** listed by name (from the project, else "Object N"); click one in the list or in the 3D view to select it, click empty space to deselect.
- **Selected object** (in the left column under the slice settings on wide screens, below settings and result on narrower ones):
  - **Position (mm):** X and Y of the object's centre on the bed. Dragging the arrows in the 3D view does the same (only along the bed: objects always rest on the bed).
  - **Rotation (°):** X, Y and Z, on top of how the file had it, kept between −180 and 180.
  - **Scale (%)** per axis and **Size (mm)** per axis. With **Uniform** on, changing one axis scales all three in proportion. 1–10 000 %.
  - **Filament** (one part) or **Part 1, Part 2, …** (several parts): the filament slot each part is printed with (#110), listed as "Slot 1 – #FF0000 · Acme PLA Basic" (the material without a Spoolman filament), with the slot's colour beside it. Copies of the same project object (build items of one object) always share their parts' slots, so changing one changes all copies.
  - **Move to plate:** the object goes to another plate at the same place on the bed, and that plate is shown.
- **Toolbar:**
  - **Arrange:** places the objects of the plate on screen in rows, the deepest first, 5 mm apart, and centres them on the bed. What doesn't fit stays outside the bed (and is marked).
  - **Lay flat:** then click a face of an object; the object turns so that face lies on the bed. The mode ends after one face.
  - **Reset object:** puts the selected object back where the file had it.
- **Filaments** (#110): the file's filament slots, numbered from 1: a project's filaments, else one slot (type and colour unknown until set). Each part is drawn in its slot's colour (grey while unknown). A Bambu Studio / OrcaSlicer project's colour painting (#121) is drawn in the slot it uses, like in the [3D preview](model-preview.md); changing a part's slot only changes its unpainted areas, as the slicer prints it.
  - **Add slot** adds a slot like the last one, up to 16. **×** removes a slot that no part uses (never the last one); the slots after it move up one number, also on the parts. Slots up to the highest one the file's painting uses can't be removed: the painting stays in the file as it is, so those slots keep their numbers.
  - With Spoolman colour selection on (see [Spoolman](spoolman.md)) a slot's circle opens the Spoolman filament picker; the chosen filament sets the slot's colour (the first of a multi-colour filament) and material, and its name is shown. Otherwise each slot has a colour picker and a material list (PLA, PETG, ABS, ASA, TPU, PA, PC, PVA, HIPS plus the slots' own types).
- **Outside the bed:** an object that sticks out of the bed or is higher than the build height is drawn orange, marked *Outside the bed* in the list and warned about in its card. Without printers there is no bed and nothing is outside.
- **Leaving** the editor with edits asks "Leave the slicer? Your changes to the layout are not saved." (a reload or closing the tab doesn't ask).
- Inputs accept a comma as decimal point; anything that isn't a number is ignored.

## Slicing

Issue #109. Left of the 3D view on wide screens (the editor page is wider than other pages), below it on narrower ones; for everyone who may use the editor.

- **Slice settings:** the same choices as the admin's *Re-slice with…* (see [server slicing](server-slicing.md#re-slice-with)), limited to the owned printers that are set up: printer, nozzle (the owned ones), process profile (or *Project's own settings* for a project on the printer and nozzle it was made for), filament profile (type to search; or *Project's filaments* for a project). It starts where *Re-slice with…* starts: a request file's last custom choice, else what the planner would pick.
- **Infill (%), Walls, Supports:** always sent with the slice. A Bambu Studio / OrcaSlicer project starts from the designer's values (from its `project_settings.config`), other files from the chosen process profile (asked from the slicer); where a profile leaves a value to OrcaSlicer's default the field starts at 15 %, 2 walls, no supports. Infill and walls are whole numbers 0–100.
- **Changing the printer** keeps each plate's layout: the plate's objects move together so the middle of all of them is the middle of the new bed. What doesn't fit is marked *Outside the bed*; slicing never re-arranges. The printer the settings start with moves the plates too if its bed differs from the one shown, without counting as an edit.
- **Filaments when slicing** (#110): every slot is sliced with the chosen filament profile in that slot's colour (an unknown colour keeps the profile's). *Project's filaments* is only offered while the editor has as many slots as the project; with more or fewer slots the project's per-filament settings are extended (copies of the last filament) or cut to the slot count. The result lists per plate which slot used how much. The price uses each slot's Spoolman filament (its price per gram) where one is chosen, else the normal pricing.
- **Project printer settings:** on the printer and nozzle a project was made for, its own printer settings are kept also with a chosen process profile, because OrcaSlicer prints overlapping parts with other filaments when a printer profile is loaded over a multi-colour project.
- **Slice** sends the plates and every object exactly as they are on screen (also objects outside the bed; OrcaSlicer then refuses that plate) and shows **Slice result**:
  - *Waiting for slicer…* while queued, *Slicing…* while running (the page asks every 2 seconds).
  - Per plate: weight, print time and the filament colours, or why OrcaSlicer refused the plate. Empty plates are left out. The total and, with an automatic price, *~ price (estimate, one copy)* (*partial estimate* when some filament had no grams or price).
  - **Edited since slicing** once the arrangement or a setting changes after the slice was asked for.
  - A failed slice shows its reason (slicer unreachable, timed out, *Replaced by a newer slice*, *Server slicing was switched off*).
- **One slice per user:** a new slice replaces the user's slice that is still waiting; a running one finishes. Editor slices go before the uploads' queue and use the same single slicer. At most 20 slices a minute per user. A result is kept for an hour.
- **What is sliced:** the file is rewritten to a 3MF with the new layout (a temporary file, deleted after slicing):
  - A Bambu Studio / OrcaSlicer project keeps everything of its own (settings, filaments, object settings, painting); only the build items' transforms, the plates and the parts' filaments (`extruder`) in `model_settings.config` change, and with a different slot count or *Project's filaments* the filament settings in `project_settings.config`. Objects not on any plate are left out; old G-code and slice info are dropped. With *Project's own settings* the infill, walls and supports are written into its `project_settings.config`; otherwise they go to the slicer as overrides.
  - An STL or another 3MF becomes a new OrcaSlicer project: one object per build item with its meshes (each with its slot as `extruder`), and the plates.
  - Plates are placed the way OrcaSlicer finds them (plate N at a fixed offset next to plate 1, 1.2 × the bed apart, in a square grid), so the slicer puts each object on the plate it is on in the editor.

## G-code preview

Issue #113. After a finished slice of exactly what is on screen, **Preview G-code** (toolbar) shows the selected plate's toolpaths instead of the objects; **Back to model** returns. Editing anything, changing a slice setting or slicing again leaves the preview.

- The plate buttons switch plates; a plate OrcaSlicer refused, or one with nothing on it, says so instead.
- Under the view: a **layer slider** ("Layer 42 / 180 · 8.40 mm") shows the layers 1 to the chosen one, **Colour by** *Type* (outer and inner wall, sparse and solid infill, top/bottom, support, support interface, bridge, other: skirt, brim, prime tower) or *Filament* (the slots' colours), and a legend of what the plate uses.
- Only extrusion moves are drawn, as thin lines; travel moves and the start G-code (purge lines) are left out. Arcs (G2/G3) are drawn in 1 mm pieces.
- Arrange, Lay flat and Reset object are disabled and objects can't be picked while previewing.
- Everyone who may use the web slicer sees it; downloading G-code stays admin-only ([saved G-code](server-slicing.md#saved-g-code)).
- The G-code of editor slices is always kept for the preview (an hour, newest slice per user), whatever *Save G-code* says; that setting only decides what a request file keeps.
- The browser reads both OrcaSlicer's own markers (`;LAYER_CHANGE`, `;Z:`, `;TYPE:`) and the Bambu ones it writes for Bambu printers (`; CHANGE_LAYER`, `; Z_HEIGHT:`, `; FEATURE:`); about 25 ms for a 1 MB plate.

## Send to PrintBridge

Issue #111. A primary button at the end of the toolbar saves the layout as a project 3MF and stores it in a request: **Create request** for a draft, **Save to request** for a request file (the dialog has the same title; its button is *Create request* or *Save*). The file keeps its name with `.3mf` (`part.stl` → `part.3mf`).

- **From a draft:** a dialog asks for the request's name (starts as the file's name without extension), description and quantity, with the rules of *New request*. Sending creates the request with the project as its only file, closes the draft and opens the request.
- **From a request file:** a dialog offers **Add as new file** (quantity 1) or **Replace <name>** (the project gets the file's quantity, the original file is removed and the new one is listed last). The same rules as *Add files* / *Remove*: the owner while the request is *Submitted*, the admin always. Who may do neither doesn't see the button (the API answers `409`); they can still edit and slice.
- **What is written:** the same project as for slicing (see [Slicing](#slicing)): placements, plates (empty plates dropped, the rest renumbered, names kept), the parts' slots, and the slots' colours in the project's filaments (a project's per-filament settings follow the slot count). A project keeps its settings, painting and modifiers; an STL or plain 3MF becomes a new OrcaSlicer project. The slots' materials aren't written; a project keeps its own filament types.
- **Slicing result:** when the last slice is finished and nothing changed since, it comes along: the file's Model card shows that result right away (as sliced with the editor's printer and profiles) and it isn't sliced again. Otherwise the file is queued for server slicing as usual, on the printer the rules pick (the plates are then placed on that printer's bed).
- **G-code** (#112): with *Save G-code* on (Settings → Slicing), a slice that comes along also brings its G-code, which the admin can download on the Model card (see [saved G-code](server-slicing.md#saved-g-code)). A queued file gets its G-code when it is sliced.
- **Filaments:** with Spoolman colour selection on, each slot's Spoolman filament becomes the file's filament choice for the colours that slot printed (per plate), as if chosen with the picker. Without a slice, the file's colours are matched to the slots by colour (and type when both are known); a file without colours takes the filament of its only slot. Colours nothing matched are left to automatic matching (#76) as usual.
- **Outside the bed:** the dialog warns how many objects stick out of the bed; sending is still allowed.
- The new file is analysed like every upload (model details, preview). It goes through the upload checks: allowed types (`.3mf` must be allowed) and the size limit.

## Limits and errors

| Case | What the user sees |
|---|---|
| More placed triangles than the preview allows (`printbridge.preview.max-triangles`, 2 million) | "This model is too detailed for the slicer" |
| A file the model reader refuses (no geometry, broken) | "This file can't be opened in the slicer" |
| A draft of someone else, or a request the user can't see | `404` |
| Slicing: a printer that isn't owned or set up, a nozzle it doesn't own, a profile the slicer doesn't know, a missing infill/walls/supports, a plate listed twice, an object on a plate that doesn't exist or with an invalid place, a part on a slot that doesn't exist or listed twice, copies of one object with different slots, *Project's filaments* with another slot count | `400` with the reason, under *Slice result* |
| Slicing or sending: more than 20 a minute | `429` |
| Sending to a request whose files the caller may no longer change | `409` "Files can only be changed while the request is submitted" |
| Sending: the project is larger than the upload limit, or `.3mf` isn't an allowed upload type | `400` with the reason, in the dialog |
| Slicing: the slicer can't be reached to check the profiles | `503` |
| No WebGL, or the 3D code can't be downloaded | "Your browser can't show 3D (WebGL is off or not supported)." |

*Open in slicer* is shown for every analysed file; a model over the limit shows the message above in the editor.

## How it works

- **Scene:** `EditorSceneReader` (backend, `modelfile`) reads a file like `PreviewMeshReader`, but per object: one object per 3MF build item (an STL is one object), its parts in the object's own coordinates (components applied, the build item's transform not), and a `placement` (the build item's transform, moved onto the bed). Bambu Studio / OrcaSlicer object names, the filaments (slots) and each part's filament are read from `model_settings.config` and `project_settings.config`; a part is the object's top-level component (or the object itself), and copies keep their 3MF object id. A painted part (#121) gives one mesh per filament its painting uses, marked `painted` with its `paintedSlot`; all meshes of a part carry the part's own `slot`. `SceneEncoder` writes it in the preview's binary layout with magic `PBS1` (see [API](../api.md#web-slicer-logged-in)).
- **Editor maths** (`editor-model.ts`): the file's rotation and scale stay in a fixed `base` matrix per object (centred on the object's box); the user's edits are a position (x, y), a rotation and a scale on top of that. The height is always worked out so the lowest point is on the bed. `buildItem` keeps track of which item of the file an object is, so #109/#111 can write the edits back.
- **3D view** (`editor-canvas.ts`): Three.js with orbit controls and a move handle (`TransformControls`, x and y only); it only renders when something changes. Clicks are told apart from drags by distance.
- **Drafts:** `slicer_drafts` table, files under `STORAGE_PATH/drafts/<user id>/`; `DraftCleanup` (Quarkus scheduler, hourly) removes expired ones.

- **Sending** (#111): `EditorSendService` writes the project with `EditorSliceService.writeForSending` (a temporary file) and hands it to `PrintRequestService` like an upload (`create`, `addFile`, `replaceFile`). What happens after the analysis is passed in (`AfterAnalysis`): `SlicingService.storeSliced` stores the editor's slice as the file's result (when its source, plates, objects and slots equal what is sent), else the file is queued; then the slots' filaments are chosen.
- **Editor slices** (#109): kept in memory only (`EditorSliceStore`), never in the database. `PrioritySliceQueue` holds them and `SliceWorker` takes them before the `slice_results` queue. `ProjectFileWriter` writes the layout: `BambuProjectRewriter` streams a project's zip and rewrites the root model (StAX) and `model_settings.config` (DOM); `NewProjectWriter` writes a new project. `DraftCleanup` also forgets results older than an hour.

## Data

- `app_settings.web_slicer_access` (V20): `OFF`, `ADMINS` or `EVERYONE`.
- `slicer_drafts` (V20): `owner_id` (`ON DELETE CASCADE` from users), `original_filename`, `storage_path`, `file_type`, `size_bytes`, `created_at`.

## Not included (in #108–#113)

Per-slot filament profiles (every slot uses the one chosen filament profile). Editing a request file in place (sending always makes a new file), sending several drafts as one request. Infill, walls and supports chosen with a process profile only reach the sent file through its slice result; a queued file is sliced with the rules' settings. Out of #105 entirely: duplicating or deleting objects, several files in one scene, a G-code preview on the request page, playing the print back move by move or drawing real line widths, touch-optimised controls, painting or changing colour painting (existing painting is shown, #121), sending to a printer, undo.
