import { InjectionToken } from '@angular/core';
import { Vector3 } from 'three';
import { PreviewBed } from '../../../core/models/model-preview.model';
import { EditorScene } from '../../../core/models/web-slicer.model';
import { isWebGlAvailable } from '../../../shared/model-viewer/preview-scene-factory';
import { EditorObject, ObjectShape } from './editor-model';

/** What the editor shows of one object. */
export interface CanvasObject {
  object: EditorObject;
  shape: ObjectShape;
  outside: boolean;
  /** "#RRGGBB" per mesh of the object, from its slot (#110); null for the neutral colour. */
  colors: (string | null)[];
}

/** Sliced toolpaths as the canvas draws them (#113): line segments with a colour per end. */
export interface ToolpathView {
  /** Start and end (x, y, z) per segment, in bed millimetres. */
  positions: Float32Array;
  /** r, g, b (0–1) per segment end. */
  colors: Float32Array;
}

/** What the canvas tells the editor page. */
export interface EditorCanvasEvents {
  /** An object was clicked (or nothing: null). */
  selected(id: number | null): void;
  /** An object was dragged to a new place on the bed (its centre's x, y). */
  moved(id: number, x: number, y: number): void;
  /** In lay-flat mode, a face of an object was clicked; its normal on the bed's axes. */
  facePicked(id: number, normal: Vector3): void;
}

/** What the editor page needs from the 3D canvas; replaced by a fake in tests. */
export interface EditorCanvasHandle {
  /** Builds the meshes of a newly loaded scene. */
  load(scene: EditorScene, shapes: readonly ObjectShape[]): void;
  /**
   * Shows the objects of `plate` where they are now; `frame` points the camera at the plate
   * (when switching plates), otherwise it stays where it is.
   */
  show(
    plate: number,
    objects: readonly CanvasObject[],
    selectedId: number | null,
    frame: boolean,
  ): void;
  /** Shows another bed (another printer was chosen, #109). */
  setBed(bed: PreviewBed | null): void;
  /** Whether clicking picks a face to lay flat instead of selecting. */
  setLayFlatMode(on: boolean): void;
  /**
   * Shows sliced toolpaths instead of the objects, which can't be picked meanwhile (#113);
   * null shows the objects again.
   */
  showToolpaths(toolpaths: ToolpathView | null): void;
  /** Draws only the first `segments` toolpath segments: the layers up to the chosen one. */
  setToolpathRange(segments: number): void;
  dispose(): void;
}

export interface EditorCanvasFactory {
  isAvailable(): boolean;
  create(
    host: HTMLElement,
    bed: PreviewBed | null,
    events: EditorCanvasEvents,
  ): Promise<EditorCanvasHandle>;
}

/** The Three.js canvas is only loaded with the editor page, which is itself loaded on demand. */
export const EDITOR_CANVAS_FACTORY = new InjectionToken<EditorCanvasFactory>(
  'EDITOR_CANVAS_FACTORY',
  {
    providedIn: 'root',
    factory: () => {
      return {
        isAvailable: isWebGlAvailable,
        create: async (host: HTMLElement, bed: PreviewBed | null, events: EditorCanvasEvents) => {
          const { EditorCanvas } = await import('./editor-canvas');
          return new EditorCanvas(host, bed, events);
        },
      };
    },
  },
);
