# Print requests, STL/3MF uploads and links

Issue: #4 (part of #2); several files per request, quantities and upload settings: #23; links: #59.

## What it does

- **My requests** (start page, *My requests* in the navbar): the logged-in user's own requests, newest first. Shows the name, a status badge (with the [item progress](admin-review.md#item-statuses), e.g. "2/3 completed", from Accepted on), the price ("Price pending" until the admin sets one, see [admin review](admin-review.md)) and the creation date. It's a table on wider screens and cards on phones. With no requests yet, the page shows a *New request* button (plus a hint to create accounts for the admin).
- **New request** (*New request* in the navbar, `/requests/new`):
  - Fields: name (required, max 100), description (optional, max 2000) and one or more model files (`.stl` or `.3mf`) and/or [links](#links).
  - The file input takes several files at once; choosing again adds more. Each file is a row with its name, size, a **quantity** (copies, 1–100, default 1), *Remove* and *Show 3D preview* ([3D preview](model-preview.md)). Under the input: "3 of 10 files · max 100 MB each".
  - Every file is checked in the browser before uploading (extension, not empty, size per file), as is the number of files; the limits come from the backend ([Settings → Uploads](#upload-settings-adminsettings)).
  - **Submitting** creates the request with the first file or link, then adds the others one at a time, each file with its own progress bar. Afterwards the new request opens.
    - If the first one fails, the error appears above the form and nothing is created.
    - If a later one fails (refused or a network error), the request keeps what worked; its page lists what wasn't added and why, so the owner can add it again with *Add files* or *Add link*.
- **Request detail** (`/requests/:id`):
  - The details card has two columns (one on phones): on the left *Requested by* (admin), *Description*, *Created* and *Last updated*; on the right *Price* and the **totals** of the request, every file times its quantity (see [model info](model-info.md#totals-of-a-request)): *Filament* (`~412 g`, with a note on estimates) and *Print time* (`~12 h 5 min (partial time)` while some files have no time yet). A decline reason gets a full-width row below.
  - Problems with a file show as badges in its Model card header, also when collapsed: *Too big for …* and *Slicing failed*.
  - **Files:** a heading with the counts ("3 files · 2 links · 9 copies · 1 declined · 2/4 completed"; a part is left out when there is nothing to say; see [item statuses](admin-review.md#item-statuses)) and *Download all (ZIP)*.
  - Every card shows the item's [status](admin-review.md#item-statuses) in its header; the admin changes it there.
  - **One Model card per file** ([model info](model-info.md)), collapsible: the first is open, the others closed. The header shows the file name, "× quantity", grams, time and the slicing / fit badges. The body starts with the file's type and size, its quantity, *Download* and *Remove*.
  - **Add files** (owner while *Submitted*, admin always): choose one or more files; they go through the same checks and limits and are uploaded one at a time with one copy each. Files that fail are listed with the reason. New files are analysed and, with server slicing on, queued. The [web slicer](web-slicer.md#send-to-printbridge) (#111) can also add a file, or replace one, with an edited project, under the same rules.
  - **Add link** (same rules): adds one [link](#links) with one copy.
  - **Leaving while files upload** (new request page and request page): the browser asks "Files are still uploading. Leave and cancel the remaining uploads?". Staying lets the upload go on; leaving cancels the file that is going up and skips the rest. Files that were already uploaded stay on the request.
  - **Quantity:** a number field per file (1–100), saved when it changes. The owner can change it while *Submitted*, the admin until the request is final.
  - **Remove** a file or link (owner while *Submitted*, admin always) asks for confirmation. The last one can't be removed; delete the request instead.
  - **Download all (ZIP)** holds every file under its original name; a duplicate name gets a number (`part (2).stl`), also when only the case differs. A request with links also gets `links.txt`, listing each link's name (or host), quantity and URL; a request with only links gets just that.
  - The admin also sees who submitted it.
  - **Edit** (#84; owner while *Submitted*, admin until the request is final): a small *✎ Edit* button next to the name opens a form under the heading with the **Name** and **Description**, filled in, plus *Save* and *Cancel*.
    - Same rules as a new request: name required (trimmed, max 100), description optional (max 2000). An empty description clears it and the page shows "–".
    - *Save* updates the page in place (*Last updated* changes) and closes the form; errors from the server show in the form. *Cancel* closes it without saving.
    - The form keeps what was typed while the page reloads the request (e.g. while files are being sliced).
  - *Cancel request* (owner while *Submitted* or *In review*, #85): see [cancelling](admin-review.md#cancelling).
  - *Delete request* asks for confirmation, then removes the request and its files.
    - Owners only get the button while the request is *Submitted*.
    - The admin always gets it.
- **Admin:** can submit their own requests like any user. Everyone's requests are in *All requests*; reviewing (status, price) is described in [admin review](admin-review.md).
- **Deleting a user** also deletes their requests and the files on disk.

## Links

Issue: #59. Instead of, or next to, files, a request can hold links to models elsewhere (Patreon, Printables, …), for example a model the requester can't share as a file. The owner downloads the model from the link themselves.

- **Adding:** *Add link* next to the file input (New request form) or next to *Add files* (request page) opens a row with **Link** (the URL) and an optional **Name**, plus *Add* (also Enter) and *Cancel*.
  - The URL must start with `http://` or `https://`, have a host and contain no spaces; at most 2048 characters. The name is at most 100 characters. Blank names are dropped. The browser checks this and the backend checks it again.
  - On the New request form a link is a row in the same list as the files: a **Link** badge, the name (or the URL's host), the URL, quantity and *Remove*. On the request page it is added right away with one copy.
- **Limits:** a link counts toward *max files per request* like a file ("3 of 10 files"). The size and extension checks don't apply.
- **A request needs at least one file or link**; it may hold only links.
- **Link card** on the request page, in the same list as the Model cards and collapsible like them: header with the **Link** badge, name (or host) and "× quantity"; body with one row: **Open link** (new tab, `rel="noopener noreferrer"`) and the URL on the left (shortened with "…" when long; the full URL shows on hover), quantity and *Remove* on the right.
- Links get **no** 3D preview, model info, slicing, fit check, *Re-slice* or single-file download. The startup backfill skips them too.
- **Totals:** links count toward the copies, but have no grams or print time. A request with links is marked like a file with a plate that couldn't be sliced: exact grams become *(partly estimated)* and the print time *(partial time)*. A request with only links has no grams or time.
- **The server never fetches a link** (no page titles or thumbnails), so it can't be used to make the server call arbitrary addresses.

## Rules

| Who | See / open | Download (file, ZIP) | Add / remove files | Quantity, name & description | Delete |
|---|---|---|---|---|---|
| Owner | own requests | own files | only while SUBMITTED (else `409`) | only while SUBMITTED (else `409`) | own, only while SUBMITTED (else `409`) |
| Other user | `404` | `404` | `404` | `404` | `404` |
| Admin | every request (*All requests*) | every file | in any status | until the request is final: DECLINED, COMPLETED or CANCELLED (else `409`) | any, in any status |

Removing the last file or link of a request is always refused (`409`). Links follow the same rules as files. The owner can also cancel their request while it is SUBMITTED or IN_REVIEW (#85, see [cancelling](admin-review.md#cancelling)); the admin can't.

## Upload validation (backend)

Every file is its own HTTP request (the first with `POST /requests`, the others with `POST /requests/{id}/files`), and each goes through the same checks (links have [their own](#links)):

1. Extension: `.stl` or `.3mf` (case-insensitive), further limited by `UPLOAD_ALLOWED_EXTENSIONS`.
2. Size: not empty and at most the *max size per file* from [the upload settings](#upload-settings-adminsettings) (default: the ceiling `UPLOAD_MAX_SIZE_MB`, default 100).
   - The HTTP layer itself rejects bodies above the ceiling with `413`. A file just under the limit can still hit it, because the multipart form adds a little overhead. The frontend shows the same "larger than" message for that.
   - nginx in the frontend image takes its `client_max_body_size` from its own `UPLOAD_MAX_SIZE_MB` (default 100), so set the same value on the frontend and the backend (the compose file in `deploy/` does). A reverse proxy in front needs a matching `client_max_body_size` as well. Because every file is uploaded on its own, these only have to fit one file.
3. Number of files: an added file or link is refused (`400`) when the request already holds *max files per request* (files and links together). The request's row is locked while adding, so two uploads at once can't both pass.
4. Content:
   - **STL:** binary if the file size is exactly 84 + 50 × the triangle count in the header (and at least one triangle). Otherwise ASCII if it starts with `solid` and has a `facet` in the first 64 KB.
   - **3MF:** must be a readable ZIP containing a `.model` part under `3D/`.

This is a sanity check, not a full parse: a file that passes may still not be printable.

## Upload settings (`/admin/settings`)

The *Uploads* card on the admin settings page:

- **Max files per request:** 1–50, default 10.
- **Max size per file:** in MB, from 1 up to the server's ceiling `UPLOAD_MAX_SIZE_MB`, default that ceiling. The card explains what to raise for more (the env var, the frontend's nginx limit, a reverse proxy's `client_max_body_size`).
- Values outside the range are refused with `400`. New uploads use the new limits right away; existing requests keep their files.
- If the ceiling is lowered in the environment later, a saved size above it is capped at the ceiling.
- The allowed extensions stay in the environment (`UPLOAD_ALLOWED_EXTENSIONS`).

## Storage

- Files are stored under `STORAGE_PATH` as `<requestId>/<random-uuid>.<ext>`. The client's filename is never used in a path; it is only kept for display and as the download name.
- In production, set `STORAGE_PATH` to an absolute path (e.g. `/data/uploads`) and mount a volume there. A relative path is resolved against the backend's working directory. The directory must not be served by a web server.
- An upload is not one database transaction (#39), so a large file doesn't hold a connection or a row lock while it is copied and read:
  1. The upload is checked. When adding a file, the request is looked at first, so an upload that will be refused isn't copied.
  2. Adding a file: the file is copied into storage, then a short transaction locks the request, checks the rules and the file limit again and inserts the file row. Creating a request: the request, the copy and the file row are one short transaction, because the directory is named after the new request's id.
  3. After the commit the model is analysed (see [model info](model-info.md)) and, with server slicing on, queued. A failure there never fails the upload.
- Disk work follows the database transaction:
  - If creating a request or adding a file fails after the file was stored, the file is removed again.
  - A removed file, and the files of deleted requests or users, are removed after the commit. A failure there is logged and leaves an orphan file; the deletion still succeeds.

## Data

- `print_requests`: owner, name, description, `final_price` (`NUMERIC(10,2)`, in the [currency](pricing.md#currency), null = pending), status (`SUBMITTED`, `IN_REVIEW`, `ACCEPTED`, `PRINTING` (V7), `DECLINED`, `COMPLETED`, `CANCELLED` (V19, #85); see [admin review](admin-review.md) for the flow), decline reason, cancel reason (V19), timestamps. `ON DELETE CASCADE` from users. `paid_at` (V3) marks when it was paid; only possible with a price.
- `request_files`: one row per file or link: `kind` (V10, `FILE`/`LINK`, existing rows `FILE`), `quantity` (V8, 1–100, existing files got 1), and either the file columns (original filename, storage path, type `STL`/`THREE_MF`, size) or the link columns (`url`, optional `link_name`). A check constraint keeps the other kind's columns empty. `ON DELETE CASCADE` from requests; a file's model info and slicing result go with it.
- `app_settings.upload_max_files` / `upload_max_file_size_mb` (V8): the upload settings; `NULL` means the default.

## Not included

Review (see [admin review](admin-review.md)), comments, the price estimate ([pricing](pricing.md), #72). Choosing filaments per colour is in [Spoolman filaments](spoolman.md) (#11). Out of #23: reordering files, per-file prices (per-file statuses came with [#61](admin-review.md#item-statuses)), uploading folders or ZIPs to unpack, changing the allowed extensions in the app, resumable uploads. Out of #59: attaching the real file to a link later (the admin uses *Add files* and removes the link), editing a link, fetching titles or thumbnails, allowing only certain sites. Out of #84: an edit history or "edited" marker, notifying the other side.
