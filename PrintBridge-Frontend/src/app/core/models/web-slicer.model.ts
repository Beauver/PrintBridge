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

/** A mesh of an object, in the object's own coordinates (mm). */
export interface ScenePart {
  /** "#RRGGBB" filament colour; null for the neutral colour. */
  color: string | null;
  /** x, y, z per vertex. */
  positions: Float32Array;
  /** Three vertex indices per triangle. */
  indices: Uint32Array;
}

/** One placed object of a model file: an STL, or a build item of a 3MF. */
export interface SceneObject {
  /** Which build item of the file it is (0-based, in file order). */
  buildItem: number;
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
  objects: SceneObject[];
}
