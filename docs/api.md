# API

All endpoints are under `/api`. Errors handled by the app return `{"message": "..."}`; validation errors return Quarkus' format with a `violations` list (`field`, `message`).

## Setup

| Method | Path | Access | Body | Response |
|---|---|---|---|---|
| GET | `/setup` | public | – | `200 {setupRequired}` |
| POST | `/setup` | public, only while no admin exists | `{username, email, password}` | `201` auth response + refresh cookie; `409` if already done; `400` invalid input |

## Licence

| Method | Path | Access | Body | Response |
|---|---|---|---|---|
| GET | `/license` | public | – | `200 {license, sourceUrl}`: `"AGPL-3.0-or-later"` and where the source of this installation is (`SOURCE_URL`), see [licence](licence.md) |

## Auth

| Method | Path | Access | Body | Response |
|---|---|---|---|---|
| POST | `/auth/login` | public | `{login, password}` (`login` = username or email, case-insensitive) | `200` auth response + refresh cookie; `401 Invalid credentials`; `429` with `Retry-After` after too many attempts (see [auth](auth.md#login-throttling)) |
| POST | `/auth/refresh` | refresh cookie | – | `200` auth response + new cookie; `401` |
| POST | `/auth/logout` | public | – | `204`, cookie cleared |
| GET | `/auth/me` | logged in | – | `200` user |
| PUT | `/auth/me` | logged in | `{username, email, changePassword, newPassword, currentPassword}` | `200` auth response + new refresh cookie; `400` invalid input or "Current password is incorrect"; `409` username/email taken; `429` after 10 tries a minute. A new password logs out every other session |

Auth response: `{accessToken, expiresIn (seconds), user}`.

## Users (admin only)

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/users` | – | `200` list of users, sorted by username |
| POST | `/users` | `{username, email, password}` | `201` user; `409` username/email taken; `400` invalid |
| PUT | `/users/{id}` | `{username, email, changePassword, newPassword}` | `200` user; `404` unknown; `409` username/email taken, or updating yourself (use `PUT /auth/me`); `400` invalid. A new password logs the user out everywhere |
| DELETE | `/users/{id}` | – | `204`; `404` unknown; `409` deleting yourself |

User: `{id, username, email, role, createdAt}`.

Validation: username 3–32 characters (`A-Z a-z 0-9 . _ -`), unique ignoring case; email valid, max 254, unique ignoring case; password at least 8 characters and at most 72 bytes in UTF-8 (72 characters for plain ASCII).

Updates (`PUT /users/{id}`, `PUT /auth/me`): the password only changes when `changePassword` is `true`, and `newPassword` is then required; otherwise `newPassword` is ignored. Keeping your own username or email isn't a conflict.

Non-admins get `403`, requests without a valid token `401`.

An endpoint with a rate limit answers `429 Too Many Requests` once the limit is passed, with a `Retry-After` header (seconds) and `{"message": "Too many attempts, try again in N seconds"}`. Currently login and `PUT /auth/me` have one.

Deleting a user also deletes their print requests and files.

## Print requests (logged in)

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/requests` | – | `200` list of the caller's own request summaries (see *Summary* below), newest first |
| GET | `/requests/upload-config` | – | `200 {maxSizeBytes, maxFiles, allowedExtensions}` (the [upload settings](features/print-requests.md#upload-settings-adminsettings)) |
| POST | `/requests` | `multipart/form-data`: `name` (1–100), `description` (optional, max 2000), either `file` (`.stl`/`.3mf`) or a link (#59): `url` (`http(s)`, max 2048) and `linkName` (optional, max 100); `quantity` (optional, 1–100, default 1) | `201` request + `Location`; `400` invalid input, file or link, or both or neither of `file` and `url`; `413` body larger than the limit |
| GET | `/requests/{id}` | – | `200` request; `404` unknown or not yours |
| PUT | `/requests/{id}` | `{name, description}` (#84; name required, max 100, trimmed; description max 2000, blank clears it) | `200` request; `400` invalid; `404` unknown or not yours; `409` owner when not SUBMITTED, admin when the request is final |
| POST | `/requests/{id}/cancel` | `{reason}` (#85, owner only; optional, max 2000, blank = none; the body may be left out) | `200` request, now CANCELLED; `403` admin (declines instead); `409` not SUBMITTED or IN_REVIEW; `404` unknown or not yours; `400` invalid |
| GET | `/requests/{id}/files/{fileId}` | – | `200` file bytes (`model/stl` or `model/3mf`, `Content-Disposition: attachment` with the original name); `404` (also for a link) |
| GET | `/requests/{id}/files/{fileId}/preview` | – | `200` preview mesh (`application/vnd.printbridge.mesh`, gzipped, see [3D preview](features/model-preview.md)); `404`; `422 {message}` "This model is too detailed for a preview" / "No preview available for this file" |
| GET | `/requests/{id}/files/{fileId}/plates/{plate}/thumbnail` | – | `200` the plate's PNG from a Bambu Studio / OrcaSlicer project; `404` none (STL, plain 3MF, no image) or not yours |
| POST | `/requests/{id}/files` | `multipart/form-data`: `file`, `quantity` (optional, 1–100, default 1) | `201` request; `400` invalid file or quantity, or the request already holds *max files*; `404`; `409` owner and the request is no longer SUBMITTED; `413` |
| POST | `/requests/{id}/links` | `{url, name, quantity}`: `url` `http(s)` (max 2048), `name` optional (max 100), `quantity` optional (1–100, default 1) | `201` request; `400` invalid link or quantity, or the request already holds *max files* (files and links together); `404`; `409` owner and the request is no longer SUBMITTED |
| DELETE | `/requests/{id}/files/{fileId}` | – (also removes a link) | `200` request; `404`; `409` the last file or link, or owner and the request is no longer SUBMITTED |
| PUT | `/requests/{id}/files/{fileId}/quantity` | `{quantity}` (1–100) | `200` request; `400`; `404`; `409` owner and no longer SUBMITTED, or admin and the request is final |
| PUT | `/requests/{id}/files/{fileId}/filaments` | `{wholeItem, plateIndex, originalType, originalColor, spoolmanFilamentId}` (#11): `wholeItem` `false` with a colour of a plate as the model info lists it (`originalColor` `#RRGGBB`), or `true` with the other three `null` for the whole item (a file without colours, or a link). Choosing again replaces | `200` request; `400` no such colour on that plate, colours on the file (whole item refused), a plate or colour with `wholeItem`, no plate without it, unknown filament, invalid; `404`; `409` colour selection off, owner and no longer SUBMITTED, or admin and the request is final; `503` Spoolman can't be read |
| DELETE | `/requests/{id}/files/{fileId}/filaments/{choiceId}` | – (#11) | `200` request; `404`; `409` as above |
| GET | `/requests/{id}/files/{fileId}/gcode/{plate}` | – (admin, #112) | `200` the plate's saved G-code (`text/x-gcode`, named `<file>-plate-N.gcode`); `403` for users; `404` no saved G-code for that plate |
| GET | `/requests/{id}/files/{fileId}/gcode.zip` | – (admin, #112) | `200` ZIP of every plate's saved G-code (`<file>-gcode.zip`); `403`; `404` none saved |
| GET | `/requests/{id}/files.zip` | – | `200` ZIP (`application/zip`, named after the request) with every file under its original name; duplicates get a number. With links, also `links.txt` (name or host, quantity and URL per link); `404` |
| DELETE | `/requests/{id}` | – | `204`; `404` unknown or not yours; `409` owner deleting a request that is no longer SUBMITTED |

Admin only (users get `403`):

| Method | Path | Body | Response |
|---|---|---|---|
| GET | `/requests/all?status=&q=` | – | `200` everyone's request summaries, newest first. `status`: `OPEN` (default: SUBMITTED, IN_REVIEW, ACCEPTED, PRINTING), `ALL` or one status, case-insensitive; `q`: matches name or username, ignoring case. `400` unknown status |
| PUT | `/requests/{id}/status` | `{status, declineReason}` (reason optional, max 2000, only kept when declining) | `200` request (accepting, declining and completing also move its items along, see [item statuses](features/admin-review.md#item-statuses)); `409` move not allowed, request final, or completing without a price; `404`; `400` invalid |
| PUT | `/requests/{id}/files/{fileId}/status` | `{status, declineReason}` (#61): `PENDING`, `ACCEPTED`, `DECLINED`, `PRINTING`, `COMPLETED`; reason optional, max 500, only kept when declining | `200` request; `409` move outside the item's `nextStatuses`, or the request is final; `404`; `400` invalid |
| PUT | `/requests/{id}/price` | `{finalPrice}` (in the configured currency, 0–99999999.99, max 2 decimals; `null` clears) | `200` request; `409` request final or paid; `404`; `400` invalid |
| PUT | `/requests/{id}/paid` | `{paid}` (`true`/`false`) | `200` request; `409` not ACCEPTED/PRINTING/COMPLETED, or marking paid without a price; `404`; `400` missing `paid` |
| POST | `/requests/{id}/files/{fileId}/reslice` | JSON `{printerId, nozzle, process, filament}` (#21): `process`/`filament` `null` = the project's own | `200` request (that file queued with the chosen settings); `400` printer not owned or not set up, nozzle not owned on it, profile unknown for that printer + nozzle, `null` process outside a project on its own printer and nozzle, `null` filament for a non-project; `409` slicing is off, the file is still queued/running, or it is a link; `503` the slicer can't be reached to check the profiles; `404` |
| GET | `/requests/{id}/files/{fileId}/reslice` | – | `200 {printers: [{id, model, ownedNozzles, defaultNozzle, process, filament}], project, projectPrinter, projectNozzle, start: {printerId, nozzle, process, filament, custom}}` for the *Re-slice with…* dialog (#21); `409` a link; `404` |

Allowed moves: SUBMITTED → IN_REVIEW / ACCEPTED / DECLINED; IN_REVIEW → ACCEPTED / DECLINED; ACCEPTED → PRINTING / COMPLETED; PRINTING → COMPLETED / ACCEPTED / DECLINED. DECLINED, COMPLETED and CANCELLED (only the owner's `POST /requests/{id}/cancel`) are final.

The admin can open, download and delete any request (delete in any status). Other users' requests are always `404`, never `403`, so their existence doesn't leak.

Summary: `{id, name, status, finalPrice, paidAt, ownerUsername, createdAt, itemsCompleted, itemsActive, estimatedPrice, currency}` (`itemsCompleted`, `itemsActive`: completed and not-declined items, #61; `estimatedPrice` and `currency` as in a request).
Request: `{id, name, description, status, finalPrice, declineReason, cancelReason, paidAt, ownerId, ownerUsername, createdAt, updatedAt, files, totals, nextStatuses, filamentSelection, notEnoughFilamentMessage, noMatchMessage, estimatedPrice, currency}` (`cancelReason`: the requester's reason when they cancelled it, #85, else `null`; `files` and `totals`: see below; `nextStatuses`: where the admin may move it; empty once final; `filamentSelection`: the caller may choose filaments from Spoolman now, #11; `notEnoughFilamentMessage`: the admin's warning for a filament that runs short; `estimatedPrice`: `{amount, partial}` while there is no final price and the request isn't declined or cancelled, else `null`, see [pricing](features/pricing.md); `currency`: ISO 4217 code of both prices, e.g. `EUR`, #75).
`status` is `SUBMITTED | IN_REVIEW | ACCEPTED | PRINTING | DECLINED | COMPLETED | CANCELLED`; `type` is `STL | THREE_MF`; `finalPrice` is in `currency` or `null` (pending); `paidAt` is when it was marked paid, or `null`.

`modelInfo` is what is known about the file, see [model info](features/model-info.md) and [server slicing](features/server-slicing.md): `{status, source, volumeCm3, totalGrams, weight, printSeconds, fits, fitPrinter, plates: [{index, name, width, depth, height, grams, estimated, printSeconds, fits, filaments: [{type, color, grams}], sliceError, gcodeSaved}], slicing: {enabled, status, printer, nozzle, madeForPrinter, madeForNozzle, custom, process, filament, error}}`. `fitPrinter` is the printer the fit check is for. `custom`: sliced with the admin's choice (#21), with the chosen `process` and `filament` (`null` = the project's own).
- `status` is `PENDING` (not analysed yet), `ANALYZED` or `FAILED`; unless ANALYZED, only `status` and `slicing` are set and `plates` is empty. `source` is `MESH | BAMBU`.
- `weight` is `EXACT`, `PARTLY_ESTIMATED` or `ESTIMATED`; a plate's `estimated` says whether its `grams` come from its volume.
- `slicing.status` is `null` (never queued), `QUEUED`, `RUNNING`, `DONE` or `FAILED`. `slicing.error` and the plates' `sliceError` are only filled in for the admin; `gcodeSaved` (#112) is only `true` for the admin.

## Previews (logged in)

| Method | Path | Body | Response |
|---|---|---|---|
| POST | `/previews` | `multipart/form-data`: `file` | `200` preview mesh of a file that isn't uploaded yet, on the default printer's bed; nothing is stored. `400` the same upload errors as below; `422` as for an uploaded file |

Errors are always JSON (`{message}`), also on the endpoints that otherwise return a file or a mesh.

A request has `files: [{id, kind, originalFilename, type, sizeBytes, url, linkName, quantity, status, declineReason, nextStatuses, createdAt, modelInfo, filamentChoices, unmatchedColors}]` and `totals: {files, links, declined, completed, copies, grams, weight, printSeconds, printTimePartial, fits}` (every file and link times its quantity, declined items left out except in `files`, `links` and `declined`; see [model info](features/model-info.md#totals-of-a-request)). `kind` is `FILE` or `LINK` (#59): a file has `originalFilename`, `type`, `sizeBytes` and `modelInfo`; a link has `url` and maybe `linkName`, and those file fields are `null`.

`filamentChoices` (#11, see [Spoolman filaments](features/spoolman.md)): `[{id, wholeItem, source, plateIndex, originalType, originalColor, spoolmanFilamentId, name, vendor, material, color, colors, chosenAt, orphaned, inSpoolman, gramsLeft, gramsNeeded, notEnough}]`. Name, vendor, material and colour(s) are a copy from when it was chosen. `orphaned`: the file no longer has that colour on that plate. `inSpoolman` and `gramsLeft` are `null` while the integration is off or Spoolman can't be read. `gramsNeeded`: what the whole request needs of that filament (`null` when unknown); `notEnough`: less is left than that, or nothing. `source`: `MANUAL` or `AUTO` (automatic matching, #76). `unmatchedColors`: `[{plateIndex, originalType, originalColor}]`, colours automatic matching found no close filament for and nobody decided on since.

Upload errors (`400 {message}`): `Only .stl, .3mf files are allowed`, `The file is empty`, `The file is larger than N MB`, `The file is not a valid STL file` / `3MF file`, `A request can hold at most N files and links`, `Add a model file or a link`. Link errors: `The link must start with http:// or https://`, `The link is not a valid web address`, `The link must be at most 2048 characters`, `The link name must be at most 100 characters`. A missing name gives a validation error (`violations`).

## Settings (admin only)

| Method | Path | Body | Result |
|---|---|---|---|
| GET | `/settings` | – | `200 {slicing: {enabled, timeoutMinutes, webSlicer}, defaultPrinterId, printers: [{id, model, buildPlate: {x, y, z}, ownedNozzles, defaultNozzle, process, filament}], uploads: {maxFiles, maxFileSizeMb, ceilingMb}, spoolman: {enabled, colorSelection, prices, autoMatch, matchTolerance, notEnoughMessage, noMatchMessage}, pricing: {currency, markup, pricePer100Grams}}` (`notEnoughMessage` and `noMatchMessage` with the default filled in) |
| PUT | `/settings/pricing` | `{currency (ISO 4217, any case; stored upper case, #75), markup (0.01–100), pricePer100Grams (0–1000)}`, at most 2 decimals each (#72) | `200` settings; `400` invalid or unknown currency |
| PUT | `/settings/spoolman` | `{enabled, colorSelection, prices, autoMatch, matchTolerance (1–100), notEnoughMessage, noMatchMessage}` (#11, `prices` #72, matching #76); switching on needs `SPOOLMAN_URL`, colour selection and prices need `enabled`, `autoMatch` needs `colorSelection`; texts optional, max 300; `notEnoughMessage` optional, max 300, empty or the default = the default text | `200` settings; `400` invalid |
| PUT | `/settings/uploads` | `{maxFiles (1–50), maxFileSizeMb (1 up to the ceiling UPLOAD_MAX_SIZE_MB)}` | `200` settings; `400` invalid |
| PUT | `/settings/slicing` | `{enabled, timeoutMinutes (1–60), webSlicer (`OFF`, `ADMINS`, `EVERYONE`; #108), saveGcode (#112)}`; switching on needs at least one printer, with nozzles and profiles for every printer; `webSlicer` other than `OFF` needs `enabled` | `200` settings; `400` invalid |
| POST | `/settings/printers` | `{model, buildPlate: {x, y, z} (whole mm 1–2000), ownedNozzles, defaultNozzle, process, filament}`; the default nozzle must be owned; while slicing is on, nozzles and profiles are required. The first printer becomes the default | `201` settings; `400` invalid; `409` model already added |
| PUT | `/settings/printers/{id}` | same as POST | `200` settings; `400`; `404`; `409` |
| DELETE | `/settings/printers/{id}` | – | `200` settings (the oldest remaining printer becomes the default); `404`; `409` last printer while slicing is on |
| PUT | `/settings/printers/{id}/default` | – | `200` settings; `404` |

Switching slicing off drops queued jobs.

## Web slicer (logged in)

Issue #108, see [web slicer](features/web-slicer.md). Except `status` and closing a draft, every endpoint answers `403 {message: "The web slicer is not available"}` while server slicing is off or the setting doesn't include the caller's role.

| Method | Path | Body | Result |
|---|---|---|---|
| GET | `/web-slicer/status` | – | `200 {available}` for the caller |
| GET | `/web-slicer/drafts` | – | `200 [{id, filename, sizeBytes, createdAt, expiresAt}]`, the caller's own, newest first |
| POST | `/web-slicer/drafts` | `multipart/form-data`: `file` | `201` draft; `400` the same upload errors as a request upload; `409` already 3 drafts open. Rate limited per user (20 a minute) |
| DELETE | `/web-slicer/drafts/{id}` | – | `204`; `404` unknown or not yours. Also works while the web slicer is off |
| GET | `/web-slicer/drafts/{id}/scene` | – | `200` editor scene (`application/vnd.printbridge.scene`, gzipped, see below) on the default printer's bed; `404`; `422` "This model is too detailed for the slicer" / "This file can't be opened in the slicer" |
| GET | `/web-slicer/requests/{id}/files/{fileId}/scene` | – | `200` editor scene of a request file, for whoever may download it, on the bed its preview uses; `404`; `422` as above |
| GET | `/web-slicer/drafts/{id}/slice-options`, `/web-slicer/requests/{id}/files/{fileId}/slice-options` | – | `200 {printers: [{id, model, ownedNozzles, defaultNozzle, process, filament, bed: {x, y, z}}], project, projectPrinter, projectNozzle, start: {printerId, nozzle, projectSettings, process, projectFilaments, filament}, projectOverrides: {infill, wallLoops, supports} \| null, projectSlots, filamentSelection}` (#109, #110: `projectSlots` the project's filament count, 0 otherwise; `filamentSelection` whether slots are picked from Spoolman); `404` |
| GET | `/web-slicer/profiles?printerId=&nozzle=` | – | `200 {machine, processes, filaments}` for an owned printer and nozzle; `400` not owned; `503` slicer unreachable |
| GET | `/web-slicer/process-overrides?process=` | – | `200 {infill, wallLoops, supports}` of a process profile, `null` where it leaves the value to OrcaSlicer's default; `400` no profile given; `503` the slicer can't be reached or doesn't know the profile |
| POST | `/web-slicer/drafts/{id}/slices`, `/web-slicer/requests/{id}/files/{fileId}/slices` | `{printerId, nozzle, projectSettings, process, projectFilaments, filament, overrides: {infill, wallLoops, supports}, plates: [{index, name}], objects: [{buildItem, plate, placement, parts: [{part, slot}]}], slots: [{type, color, spoolmanFilamentId}]}` (1–16 slots, slot 1 first) | `202` slice (below), queued; replaces the caller's waiting slice. `400` invalid choice or layout; `404`; `422` as for the scene; `429` over 20 a minute per user; `503` slicer unreachable |
| POST | `/web-slicer/drafts/{id}/send` | `{name, description, quantity, layout: {plates, objects, slots}, sliceId}` (#111; `layout` as in a slice request, `sliceId` optional) | `201` the new request (as `GET /requests/{id}`); the draft is closed. `400` invalid fields, layout or upload; `404`; `422` as for the scene; `429` over 20 a minute |
| POST | `/web-slicer/requests/{id}/files/{fileId}/send` | `{mode: ADD_FILE \| REPLACE_FILE, layout, sliceId}` (#111) | `200` the request. `409` the caller may no longer change its files; `400`; `404`; `422`; `429` as above |
| GET | `/web-slicer/slices/{sliceId}/plates/{plate}/gcode` | – (#113; `plate` is the editor's plate) | `200` the plate's G-code (`text/x-gcode`, gzipped); `403` no web slicer access; `404` unknown slice, someone else's, older than an hour, or a plate without G-code |
| GET | `/web-slicer/slices/{sliceId}` | – | `200 {id, status, error, printer, nozzle, plates: [{index, name, grams, printSeconds, filaments: [{slot, type, color, grams}], error}], grams, printSeconds, price: {amount, partial} \| null, currency}`; `404` unknown, someone else's or older than an hour |

The scene has the preview mesh's layout (`MeshEncoder`) with magic `PBS1` and a header `{bed, plates: [{index, name}], slots: [{type, color}], objects: [{buildItem, objectId, name, plate, placement, parts: [{part, slot, painted, paintedSlot, vertices, triangles}]}]}`: one object per build item (copies share `objectId`), its meshes in the object's own coordinates (`part` the part a mesh belongs to, `slot` its part's filament slot, 1-based; `painted` when the mesh is the part's colour painting with one filament, printed with `paintedSlot` whatever the part's slot, #121), `placement` the 3MF transform (12 numbers, row vectors) that puts it on the bed. The arrays follow per part of every object, in order.

## Spoolman

Issue #11, see [Spoolman filaments](features/spoolman.md).

| Method | Path | Who | Result |
|---|---|---|---|
| GET | `/spoolman/status` | admin | `200 {configured, reachable, url, version, message}`; never fails, the reason is in `message` |
| GET | `/spoolman/filaments` | logged in | `200 [{id, name, vendor, material, color, colors, gramsLeft}]`: every filament, used-up ones too, sorted by material, vendor and name. `gramsLeft`: summed over its spools that aren't archived, `null` when a spool's weight is unknown. `409` colour selection is off; `503` Spoolman can't be read |

## Slicer (admin only)

What the slicer service offers, for the settings page. `503 {message}` when it isn't set up or can't be reached (except `status`).

| Method | Path | Result |
|---|---|---|
| GET | `/slicer/status` | `200 {configured, reachable, orcaVersion, message}` |
| GET | `/slicer/printers` | `200 [{model, vendor, nozzles: [{diameter, machine, bed: {x, y, z}}]}]` |
| GET | `/slicer/profiles?printer=&nozzle=` | `200 {machine, processes, filaments}`; `400` missing/invalid parameters |
