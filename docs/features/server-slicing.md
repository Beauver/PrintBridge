# Server slicing

Issue: #15 (builds on [model info](model-info.md), #12). The spike report is on the issue.

Uploads are sliced on the server with [OrcaSlicer](https://github.com/OrcaSlicer/OrcaSlicer), once, on one of the admin's printers, so the Model card shows exact filament and print time even when the requester didn't slice the model. It is optional: it needs the slicer service (`PrintBridge-Slicer`, `SLICER_URL`) and is switched on in the admin settings.

## Settings (`/admin/settings`)

The page has one tab per card (#11): *Printers*, *Slicing*, *Uploads*, [*Spoolman*](spoolman.md) and [*Pricing*](pricing.md) (#72); `?tab=` opens one.

**Printers** card (also used for the [fit check](model-info.md), with or without slicing):

- A list of the printers you own; **Add printer**, **Edit**, **Remove** and **Make default** per printer. The first printer you add becomes the default. Removing the default makes the oldest remaining printer the default; the last printer can't be removed while slicing is on.
- **Printer:** every printer model OrcaSlicer has profiles for (430 in 2.5); a model can only be added once. Choosing one preselects its 0.4 mm nozzle (or the first) and fills in its build plate. While the slicer can't be reached, the model is typed in instead (slicing needs OrcaSlicer's exact name).
- **Build plate** X/Y/Z in whole mm (1–2000), required.
- **Nozzles you own** (checkboxes, the sizes the printer has profiles for) and the **default nozzle** (one of them): used for STL files and for projects made for a nozzle you don't own on this printer.
- **Process and filament profile** for the default nozzle, from OrcaSlicer's profiles compatible with that printer + nozzle. The filament field searches as you type and only accepts a listed profile.
- Nozzles and profiles may stay empty while slicing is off; while it is on, every printer needs them.

**Server slicing** card:

- **Status line:** whether the slicer is set up and reachable, with OrcaSlicer's version.
- **Slice uploads on the server:** on/off. Switching it on needs at least one printer, and nozzles and profiles for every printer.
- **Timeout per file:** whole minutes, 1–60 (default 10). Covers all plates of a file; also passed to OrcaSlicer as its per-plate limit.
- **Web slicer:** *Off* (default), *Admins only* or *Admins and users*: who may open models in the [web slicer](web-slicer.md) (#108). Needs server slicing on; while slicing is off the web slicer is unavailable whatever this says.
- **Save G-code** (#112): off by default. See [Saved G-code](#saved-g-code).

## What gets sliced, and how

- New uploads are queued while slicing is on. Older requests are only sliced when the admin re-slices a file with **Re-slice with…** on its Model card (also after changing printers or profiles).
- One job at a time, in the background. The queue is the `slice_results` table, so it survives a restart (a job that was running is queued again).
- Every file is sliced once, on one printer (not once per printer). Each plate is sliced separately, so a plate OrcaSlicer refuses only loses that plate.

| File | Printer / nozzle | Process and filaments |
|---|---|---|
| STL, plain 3MF, other slicers' projects | default printer, its default nozzle (objects re-arranged) | that printer's profiles |
| Bambu/Orca project for a printer **you own**, nozzle owned on it | that printer and nozzle, with the project's printer settings | the project's |
| Bambu/Orca project for a printer **you own**, nozzle not owned on it | that printer, its default nozzle | that printer's profiles, keeping the designer's infill %, wall loops and supports on/off; your filament in every slot |
| Bambu/Orca project for a printer **you don't own** | default printer, its default nozzle (objects re-arranged) | the default printer's profiles, keeping the designer's choices as above |
| Bambu/Orca project for an owned printer without a known nozzle | that printer, its default nozzle | the project's |
| Bambu/Orca project without saved settings | default printer, its default nozzle (objects re-arranged) | the project's |

A printer counts as owned when the project names the same model (case doesn't matter); a P1S project is not sliced on an X1 Carbon.

## On the Model card

- **Slicing…** badge while queued or running; the page reloads every 3 seconds until it is done.
- When done: the server's grams, time and filaments per plate (the same type and colour from several slots are added up), and a *Sliced for* row: "Bambu Lab P1S · 0.4 mm nozzle". When it was sliced on another printer or nozzle than the project's, a *Made for* row above it shows the project's: "Bambu Lab A1 · 0.2 mm nozzle" (then the colours shown are the project's, since your filament was used for every slot).
- The fit check uses the build plate of the printer it was sliced for.
- A plate OrcaSlicer refused shows its own estimate (`~X g`); the total then says *(partly estimated)*. The admin also sees OrcaSlicer's reason under the plate.
- When the whole job failed (slicer unreachable, timed out, file missing, …) the card falls back to the file's own slice data or the estimate. The admin sees *Slicing failed: <reason>* and can re-slice; the requester just sees the fallback.
- **Re-slice with…** (admin, while slicing is on and the file isn't queued or running): see [below](#re-slice-with). The request's other files are left alone (#23).
- The plain re-slice with the rules above (#15) was removed in #21: *Re-slice with…* covers it. The rules still decide how new uploads are sliced.
- Switching slicing off drops queued jobs (a running one finishes). Switching it on again doesn't re-queue them.

## Re-slice with…

Issue: #21. The admin can re-slice one file with chosen settings, to see what a model costs and takes with another printer, nozzle or profile.

- **Dialog** (ng-bootstrap modal), "Re-slice <file name>":
  - **Printer:** the owned printers that are set up for slicing.
  - **Nozzle:** the nozzles owned on that printer. Changing the printer keeps the nozzle size when the new printer owns it, else takes its default nozzle.
  - **Process profile** (a dropdown) and **Filament profile** (a text field that filters the list as you type and only accepts a listed profile, like on the settings page): OrcaSlicer's profiles for that printer + nozzle, reloaded when either changes (spinner while loading; an error when the slicer can't be reached).
    - Projects (Bambu Studio / OrcaSlicer with saved settings) also get **Project's own settings**, but only on the printer and nozzle the project was made for (its process is tuned for that nozzle; the dialog says so otherwise), and **Project's filaments** on any printer.
  - **Starting values:** the last custom choice while its printer and nozzle are still owned; else the printer and nozzle the file was last sliced on, else the default printer and its default nozzle. Profiles: the printer's own for an STL; the project's own where possible for a project, else the printer's process with the project's filaments. A profile that doesn't fit the new printer or nozzle falls back the same way, else to the first listed.
  - **Slice** (only with a listed filament) queues the file and closes the dialog; the card shows *Slicing…* as usual. **Cancel** changes nothing.
- **How it is sliced:**

  | File | Choice | Sliced with |
  |---|---|---|
  | STL, plain 3MF, project without saved settings | process + filament (both required) | the chosen printer, nozzle and profiles; objects re-arranged |
  | Project | project's own settings | the project's printer settings on its own printer and nozzle, with the chosen filament in every slot or the project's filaments |
  | Project | a process profile | that profile with the designer's infill %, wall loops and supports on top (as for a nozzle you don't own); the chosen filament in every slot or the project's filaments; re-arranged when it is another printer than the project's |

- **Checks** (`400`): the printer must be owned and set up, the nozzle owned on it, and each chosen profile must exist for that printer + nozzle (asked from the slicer; `503` when it can't be reached). *Project's own settings* only for a project on its own printer and nozzle, *Project's filaments* only for projects. `409` while slicing is off or the file is queued or running; links can't be sliced.
- **Stored:** the choice is saved with the job when it is queued (`custom`, printer, nozzle, process, filament), so it survives a restart. When the chosen printer is removed, or no longer owns that nozzle, before the job runs, the job fails with that reason. A profile OrcaSlicer no longer knows fails it too.
- **On the card:** the *Sliced for* row adds the profiles: "Bambu Lab P1S · 0.2 mm nozzle · 0.12mm Fine @BBL P1S · Bambu PLA Basic", or "project's settings" / "project's filaments". The *Made for* row appears when a project was sliced on another printer or nozzle than its own (custom or automatic). The requester sees the same rows. The result stays until the file is re-sliced again.
- Only that file is re-sliced, not the rest of the request.

## Saved G-code

Issue #112. With **Save G-code** on, slices keep their G-code so the admin can print a file later without slicing it again.

- **What is kept:** every plate OrcaSlicer sliced, of every server slice that starts while the setting is on (new uploads, *Re-slice with…*), and of a [web slicer](web-slicer.md#send-to-printbridge) slice that comes along when sending, if the setting is on when the slice starts and when it is sent. Plates OrcaSlicer refused have none. Switching the setting off keeps what was saved; switching it on doesn't slice existing files again (use *Re-slice with…*).
- **Model card (admin):** a download icon next to each plate in the plate table, and **Download G-code (ZIP)** under it with every plate; an STL or plain 3MF gets one **Download G-code** button. Files are named `part-plate-1.gcode` and `part-gcode.zip` after the file. Requesters see nothing and get `403` from the endpoints.
- **Cleanup:** re-slicing a file deletes its G-code when it is queued; removing or replacing the file, deleting the request or the user deletes it too. Web slicer slices keep theirs (for the [preview](web-slicer.md#g-code-preview), #113) for an hour at most, and only the newest slice per user.
- **Outdated slicer service:** a slicer service from before #112 answers without G-code; the numbers are used, nothing is saved or previewed, and the backend logs a warning. Rebuild the slicer image to get G-code.
- **Disk:** a plate's G-code is often 1–50 MB. It is stored next to the model file as `<request>/gcode/<file id>/plate_N.gcode` and isn't counted in the upload limits.

## Slicer service

See [PrintBridge-Slicer/README.md](../../PrintBridge-Slicer/README.md): OrcaSlicer's command line behind a small HTTP API, about 1.6 GB, x86_64 only.

- Local: `cd local && docker compose up -d` starts it; dev mode uses `SLICER_URL=http://localhost:18000`.
- Production: `docker compose up -d` in `deploy/` starts it, and `SLICER_URL` defaults to `http://slicer:8000` (see [deployment](../deployment.md#server-slicing)). The service has no authentication: it gets no published port, only the backend reaches it.

Projects saved by Bambu Studio 2.x can hold values OrcaSlicer rejects once a process profile is loaded over them (`raft_first_layer_expansion: -1`); the service fills in OrcaSlicer's default for those.

Measured on the four sample projects and an STL: 1–5 s per file, peak memory 0.4–0.9 GB. Grams and time are within 2–3 % of Bambu Studio's own numbers.

## Data

- `app_settings`: `slicing_enabled`, `slicing_timeout_minutes` (V5), `default_printer_id` (V6), `web_slicer_access` (V20, #108), `slicing_save_gcode` (V21, #112). The upload limits (V8) are described in [print requests](print-requests.md#upload-settings-adminsettings).
- `printers` (V6): `model` (unique, case-insensitive), `build_plate_x/y/z`, `owned_nozzles` (`NUMERIC(4,2)[]`, mm), `default_nozzle`, `process`, `filament`. V6 moved the single printer of V4/V5 (when its build plate was set) into this table as the default.
- `slice_results` (V5, printer columns V6, custom choice V11: `custom`, `chosen_printer`, `chosen_nozzle`, `chosen_process`, `chosen_filament`; a `NULL` profile with `custom` means the project's own): one row per file (`ON DELETE CASCADE`): `status` (`QUEUED`, `RUNNING`, `DONE`, `FAILED`), `printer`, `nozzle`, `made_for_printer`, `made_for_nozzle`, `plates` (JSONB per plate: grams, seconds, filaments or OrcaSlicer's refusal, and `gcodeSaved`, #112), `error`, `queued_at`, `finished_at`. The G-code itself is a file in storage (see [Saved G-code](#saved-g-code)); without *Save G-code* it is thrown away.

## Not included

Sending G-code to a printer, a G-code preview, requesters downloading G-code, uploading your own profiles, slicing a file for every printer, picking the printer per request, prices ([pricing](pricing.md), #72), 3D preview (#13).
