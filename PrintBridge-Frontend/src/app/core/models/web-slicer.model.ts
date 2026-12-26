import { PreviewBed, PreviewPlate } from './model-preview.model';

/** Whether the logged-in user may use the web slicer (#108) now. */
export interface WebSlicerStatus {
  available: boolean;
}

/** A file opened on the Slicer page that doesn't belong to a request (yet). */
export interface SlicerDraft {
  id: number;
  filename: string;
  sizeBytes: number;
  /** ISO timestamp. */
  createdAt: string;
  /** ISO timestamp: when the draft is deleted if it isn't sent before. */
  expiresAt: string;
}

/** A filament slot of the file (#110): a project's filament, or the one slot of other files. */
export interface SceneSlot {
  /** "PLA"; null when the file doesn't say. */
  type: string | null;
  /** "#RRGGBB"; null when the file doesn't say (drawn in the neutral colour). */
  color: string | null;
}

/** A mesh of an object, in the object's own coordinates (mm). */
export interface ScenePart {
  /** The part it belongs to; one part may have several meshes. */
  part: number;
  /** The filament slot its part is printed with (1-based); the same for all meshes of a part. */
  slot: number;
  /**
   * The mesh is the part's colour painting with one filament (#121): it is printed with
   * `paintedSlot` whatever slot the part gets.
   */
  painted: boolean;
  /** The slot (1-based) the painting uses; only meaningful when `painted`. */
  paintedSlot: number;
  /** x, y, z per vertex. */
  positions: Float32Array;
  /** Three vertex indices per triangle. */
  indices: Uint32Array;
}

/** One placed object of a model file: an STL, or a build item of a 3MF. */
export interface SceneObject {
  /** Which build item of the file it is (0-based, in file order). */
  buildItem: number;
  /** The 3MF object it places: objects with the same one are copies that share their slots. */
  objectId: number;
  /** The name the slicer shows; null when the file has none. */
  name: string | null;
  /** The plate it is on (1-based). */
  plate: number;
  /**
   * Where the file puts the object, as a 3MF transform: m00 m01 m02 m10 m11 m12 m20 m21 m22 m30
   * m31 m32, applied to row vectors, so the last three numbers are the translation.
   */
  placement: number[];
  parts: ScenePart[];
}

/** What the web slicer's editor edits: the plates of a model file and its objects (#108). */
export interface EditorScene {
  /** Null when no printer is set up; the model is then centred on 0, 0. */
  bed: PreviewBed | null;
  plates: PreviewPlate[];
  /** At least one. */
  slots: SceneSlot[];
  objects: SceneObject[];
}

/** An owned printer the editor can slice on (#109), with the bed the editor then shows. */
export interface EditorPrinter {
  id: number;
  model: string;
  ownedNozzles: number[];
  defaultNozzle: number;
  /** Its own process and filament profiles. */
  process: string | null;
  filament: string | null;
  bed: PreviewBed;
}

/** Infill (%), wall loops and supports; null where a profile leaves it to OrcaSlicer's default. */
export interface SliceOverrides {
  infill: number | null;
  wallLoops: number | null;
  supports: boolean | null;
}

/**
 * A printer, nozzle and profiles to slice with (#109). With `projectSettings` the project's own
 * process is used and `process` is ignored; with `projectFilaments` the project's filaments.
 */
export interface EditorSliceChoice {
  printerId: number | null;
  nozzle: number | null;
  projectSettings: boolean;
  process: string | null;
  projectFilaments: boolean;
  filament: string | null;
}

/** What the editor's slice settings offer for a model (#109). */
export interface EditorSliceOptions {
  printers: EditorPrinter[];
  /** A Bambu Studio / OrcaSlicer project with saved settings. */
  project: boolean;
  projectPrinter: string | null;
  projectNozzle: number | null;
  start: EditorSliceChoice;
  /** The designer's values; null for other files. */
  projectOverrides: SliceOverrides | null;
  /** The project's filament count, which its own filaments need as slots (#110); 0 otherwise. */
  projectSlots: number;
  /** Slots are picked from Spoolman's filaments (Spoolman colour selection is on). */
  filamentSelection: boolean;
}

/** The slice settings as the editor sends them: a choice plus every override filled in. */
export interface EditorSliceSettings extends EditorSliceChoice {
  overrides: { infill: number; wallLoops: number; supports: boolean };
}

/** Where the editor put an object; `placement` as in {@link SceneObject}. */
export interface PlacedObject {
  buildItem: number;
  plate: number;
  placement: number[];
  /** The filament slot of each of its parts (#110). */
  parts: { part: number; slot: number }[];
}

/** A filament slot as it is sliced (#110); a Spoolman filament also prices its grams. */
export interface EditorSliceSlot {
  type: string | null;
  color: string | null;
  spoolmanFilamentId: number | null;
}

/** The editor's arrangement: every plate (also empty ones), every object and the filament slots. */
export interface EditorLayout {
  plates: PreviewPlate[];
  objects: PlacedObject[];
  /** Slot 1 first; at least one. */
  slots: EditorSliceSlot[];
}

/** Slice the editor's arrangement: the settings and the layout (#109). */
export interface EditorSliceRequest extends EditorSliceSettings, EditorLayout {}

/** Send a draft's project to PrintBridge as a new request (#111). */
export interface SendDraftRequest {
  name: string;
  description: string | null;
  quantity: number;
  layout: EditorLayout;
  /** The editor's slice of exactly this layout, to become the file's result; null when there is none. */
  sliceId: string | null;
}

/** Add the project to the request of the edited file, or put it in that file's place (#111). */
export type SendMode = 'ADD_FILE' | 'REPLACE_FILE';

/** Send a request file's project back to its request (#111). */
export interface SendFileRequest {
  mode: SendMode;
  layout: EditorLayout;
  /** As in {@link SendDraftRequest}. */
  sliceId: string | null;
}

/** What one slot used on a plate. */
export interface EditorSliceFilament {
  /** The slot (1-based); null when the slicer didn't say. */
  slot: number | null;
  type: string | null;
  color: string | null;
  grams: number | null;
}

/** One sliced plate: the numbers, or why OrcaSlicer refused it in `error`. */
export interface EditorSlicePlate {
  /** The editor's plate index. */
  index: number;
  name: string | null;
  grams: number | null;
  printSeconds: number | null;
  filaments: EditorSliceFilament[];
  error: string | null;
}

export type EditorSliceStatus = 'QUEUED' | 'RUNNING' | 'DONE' | 'FAILED';

/** An editor slice (#109); plates, totals and price only once it is DONE. */
export interface EditorSlice {
  id: string;
  status: EditorSliceStatus;
  error: string | null;
  printer: string;
  nozzle: number;
  plates: EditorSlicePlate[];
  grams: number | null;
  printSeconds: number | null;
  /** For one copy, with the pricing settings; null without an automatic price. */
  price: { amount: number; partial: boolean } | null;
  currency: string | null;
}

/** The file an editor works on: a draft of the Slicer page, or a request file. */
export type EditorSource =
  { kind: 'draft'; draftId: number } | { kind: 'requestFile'; requestId: number; fileId: number };
