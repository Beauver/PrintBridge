import {
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { Vector3 } from 'three';
import { errorMessage } from '../../../core/http/api-error';
import { PreviewPlate } from '../../../core/models/model-preview.model';
import { RequestFile } from '../../../core/models/print-request.model';
import { EditorScene, SlicerDraft } from '../../../core/models/web-slicer.model';
import { PrintRequestsService } from '../../requests/print-requests.service';
import { WebSlicerService } from '../web-slicer.service';
import { BoundsCache } from './bounds-cache';
import {
  CanvasObject,
  EDITOR_CANVAS_FACTORY,
  EditorCanvasEvents,
  EditorCanvasHandle,
} from './editor-canvas-factory';
import {
  addPlate,
  arrange,
  Axis,
  canRemovePlate,
  clampScale,
  EditorObject,
  Footprint,
  isOutside,
  layFlat,
  normalizeDegrees,
  ObjectShape,
  ObjectTransform,
  plateLabel,
  readObject,
  removePlate,
  renamePlate,
  sizeOf,
  Vector,
} from './editor-model';
import { HasUnsavedEdits } from './unsaved-edits.guard';

/** A plate button: "1. Lid", greyed out when empty, marked when something sticks out. */
interface PlateOption {
  index: number;
  label: string;
  empty: boolean;
  outside: boolean;
}

/** An object in the list beside the canvas. */
interface ObjectRow {
  id: number;
  label: string;
  outside: boolean;
}

/**
 * The web slicer's editor (#108): one model file, a draft of the Slicer page or a request file,
 * with its plates and objects. Objects are moved, rotated, scaled, laid flat and arranged here;
 * nothing is stored yet (slicing and sending come in #109–#111).
 */
@Component({
  selector: 'app-slicer-editor-page',
  imports: [RouterLink],
  templateUrl: './slicer-editor-page.html',
  styleUrl: './slicer-editor-page.css',
})
export class SlicerEditorPage implements HasUnsavedEdits {
  private readonly slicer = inject(WebSlicerService);
  private readonly requests = inject(PrintRequestsService);
  private readonly factory = inject(EDITOR_CANVAS_FACTORY);

  /** Route parameters: either a draft, or a request and one of its files. */
  readonly draftId = input<string>();
  readonly requestId = input<string>();
  readonly fileId = input<string>();

  private readonly host = viewChild<ElementRef<HTMLElement>>('host');
  private readonly canvas = signal<EditorCanvasHandle | null>(null);
  private shapes: ObjectShape[] = [];
  private boundsCache = new BoundsCache([]);
  private framedPlate: number | null = null;
  private canvasRequested = false;
  private destroyed = false;
  private readonly edited = signal(false);

  protected readonly scene = signal<EditorScene | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly webGl = signal(true);
  protected readonly filename = signal<string | null>(null);
  protected readonly objects = signal<EditorObject[]>([]);
  protected readonly plates = signal<PreviewPlate[]>([]);
  protected readonly selectedPlate = signal(1);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly layFlatMode = signal(false);
  /** Scaling one axis scales the others along. */
  protected readonly uniformScale = signal(true);
  protected readonly axes: readonly Axis[] = ['x', 'y', 'z'];

  /** Where the page came from, for the back link. */
  protected readonly backLink = computed((): { link: (string | number)[]; label: string } => {
    const requestId = this.requestId();
    if (requestId) {
      return { link: ['/requests', Number(requestId)], label: 'Back to the request' };
    }
    return { link: ['/slicer'], label: 'Back to the Slicer' };
  });

  /** The objects that stick out of the bed, on any plate. */
  protected readonly outsideIds = computed(() => {
    const bed = this.scene()?.bed ?? null;
    const outside = new Set<number>();
    for (const object of this.objects()) {
      if (isOutside(this.boundsCache.boundsOf(object), bed)) {
        outside.add(object.id);
      }
    }
    return outside;
  });

  protected readonly plateOptions = computed((): PlateOption[] => {
    const objects = this.objects();
    const outside = this.outsideIds();
    return this.plates().map((plate) => {
      const onPlate = objects.filter((object) => {
        return object.plate === plate.index;
      });
      return {
        index: plate.index,
        label: plateLabel(plate),
        empty: onPlate.length === 0,
        outside: onPlate.some((object) => {
          return outside.has(object.id);
        }),
      };
    });
  });

  protected readonly plateRows = computed((): ObjectRow[] => {
    const plate = this.selectedPlate();
    const outside = this.outsideIds();
    return this.objects()
      .filter((object) => {
        return object.plate === plate;
      })
      .map((object) => {
        return { id: object.id, label: object.label, outside: outside.has(object.id) };
      });
  });

  protected readonly currentPlate = computed(() => {
    const index = this.selectedPlate();
    return (
      this.plates().find((plate) => {
        return plate.index === index;
      }) ?? null
    );
  });

  protected readonly canRemoveCurrentPlate = computed(() => {
    return canRemovePlate(this.plates(), this.objects(), this.selectedPlate());
  });

  protected readonly selected = computed(() => {
    const id = this.selectedId();
    return (
      this.objects().find((object) => {
        return object.id === id;
      }) ?? null
    );
  });

  /** The selected object's size along its own axes, in mm. */
  protected readonly selectedSize = computed((): Vector | null => {
    const object = this.selected();
    if (!object) {
      return null;
    }
    return sizeOf(this.shapes[object.id], object.transform);
  });

  /** Other plates the selected object can move to. */
  protected readonly otherPlates = computed(() => {
    const object = this.selected();
    return this.plateOptions().filter((plate) => {
      return object !== null && plate.index !== object.plate;
    });
  });

  constructor() {
    effect(() => {
      const draftId = this.draftId();
      const requestId = this.requestId();
      const fileId = this.fileId();
      untracked(() => {
        this.load(draftId, requestId, fileId);
      });
    });
    effect(() => {
      const host = this.host();
      const scene = this.scene();
      if (host && scene) {
        untracked(() => {
          this.createCanvas(host.nativeElement, scene);
        });
      }
    });
    effect(() => {
      const canvas = this.canvas();
      const plate = this.selectedPlate();
      const objects = this.objects();
      const selectedId = this.selectedId();
      const outside = this.outsideIds();
      if (!canvas) {
        return;
      }
      const entries: CanvasObject[] = objects.map((object) => {
        return { object, shape: this.shapes[object.id], outside: outside.has(object.id) };
      });
      const frame = this.framedPlate !== plate;
      this.framedPlate = plate;
      canvas.show(plate, entries, selectedId, frame);
    });
    effect(() => {
      const canvas = this.canvas();
      const on = this.layFlatMode();
      canvas?.setLayFlatMode(on);
    });
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      this.canvas()?.dispose();
    });
  }

  hasUnsavedEdits(): boolean {
    return this.edited();
  }

  protected selectPlate(index: number): void {
    this.selectedPlate.set(index);
    if (this.selected()?.plate !== index) {
      this.selectedId.set(null);
    }
  }

  protected selectObject(id: number | null): void {
    this.selectedId.set(id);
  }

  /** Moves the selected object's centre to `value` mm on `axis`. */
  protected setPosition(axis: 'x' | 'y', value: string): void {
    const position = parseNumber(value);
    if (position === null) {
      return;
    }
    this.updateSelected((transform) => {
      return { ...transform, [axis]: position };
    });
  }

  protected setRotation(axis: Axis, value: string): void {
    const degrees = parseNumber(value);
    if (degrees === null) {
      return;
    }
    this.updateSelected((transform) => {
      return {
        ...transform,
        rotation: { ...transform.rotation, [axis]: normalizeDegrees(degrees) },
      };
    });
  }

  /** Sets the scale of one axis in % (all axes while the scale is uniform). */
  protected setScalePercent(axis: Axis, value: string): void {
    const percent = parseNumber(value);
    if (percent === null || percent <= 0) {
      return;
    }
    this.setScaleFactor(axis, clampScale(percent / 100));
  }

  /** Sets the size along one axis in mm (all axes in proportion while the scale is uniform). */
  protected setSize(axis: Axis, value: string): void {
    const size = parseNumber(value);
    const object = this.selected();
    if (size === null || size <= 0 || !object) {
      return;
    }
    const original = this.shapes[object.id].size[axis];
    if (original <= 0) {
      return;
    }
    this.setScaleFactor(axis, clampScale(size / original));
  }

  protected toggleUniformScale(): void {
    this.uniformScale.update(toggle);
  }

  /** Puts the selected object back where the file had it. */
  protected reset(): void {
    const object = this.selected();
    if (!object) {
      return;
    }
    this.updateSelected(() => {
      return object.original;
    });
  }

  protected toggleLayFlat(): void {
    this.layFlatMode.update(toggle);
  }

  /** Places the objects of the plate on screen in rows on the bed. */
  protected arrangePlate(): void {
    const plate = this.selectedPlate();
    const footprints: Footprint[] = this.objects()
      .filter((object) => {
        return object.plate === plate;
      })
      .map((object) => {
        return { id: object.id, bounds: this.boundsCache.boundsOf(object) };
      });
    const moves = arrange(footprints, this.scene()?.bed ?? null);
    if (moves.size === 0) {
      return;
    }
    this.objects.update((objects) => {
      return objects.map((object) => {
        const move = moves.get(object.id);
        if (!move) {
          return object;
        }
        return {
          ...object,
          transform: {
            ...object.transform,
            x: object.transform.x + move.x,
            y: object.transform.y + move.y,
          },
        };
      });
    });
    this.edited.set(true);
  }

  protected addPlate(): void {
    const plates = addPlate(this.plates());
    this.plates.set(plates);
    this.selectPlate(plates[plates.length - 1].index);
    this.edited.set(true);
  }

  protected removeCurrentPlate(): void {
    const index = this.selectedPlate();
    if (!this.canRemoveCurrentPlate()) {
      return;
    }
    const result = removePlate(this.plates(), this.objects(), index);
    this.plates.set(result.plates);
    this.objects.set(result.objects);
    this.selectPlate(Math.max(1, index - 1));
    this.edited.set(true);
  }

  protected renameCurrentPlate(name: string): void {
    this.plates.set(renamePlate(this.plates(), this.selectedPlate(), name));
    this.edited.set(true);
  }

  /** Moves the selected object to another plate, at the same place on the bed. */
  protected moveToPlate(value: string): void {
    const plate = Number(value);
    const id = this.selectedId();
    if (id === null || !Number.isInteger(plate) || plate < 1) {
      return;
    }
    this.objects.update((objects) => {
      return objects.map((object) => {
        if (object.id !== id) {
          return object;
        }
        return { ...object, plate };
      });
    });
    this.edited.set(true);
    this.selectedPlate.set(plate);
  }

  /** What the 3D canvas reports, as methods so tests can call them. */
  protected onCanvasMoved(id: number, x: number, y: number): void {
    this.updateObject(id, (transform) => {
      return { ...transform, x, y };
    });
  }

  protected onFacePicked(id: number, normal: Vector3): void {
    this.updateObject(id, (transform) => {
      return layFlat(transform, normal);
    });
    this.selectedId.set(id);
    this.layFlatMode.set(false);
  }

  /** Rounds a number for a field: at most two decimals. */
  protected round(value: number): number {
    return Math.round(value * 100) / 100;
  }

  private setScaleFactor(axis: Axis, factor: number): void {
    const uniform = this.uniformScale();
    this.updateSelected((transform) => {
      if (uniform) {
        const ratio = factor / transform.scale[axis];
        return {
          ...transform,
          scale: {
            x: clampScale(transform.scale.x * ratio),
            y: clampScale(transform.scale.y * ratio),
            z: clampScale(transform.scale.z * ratio),
          },
        };
      }
      return { ...transform, scale: { ...transform.scale, [axis]: factor } };
    });
  }

  private updateSelected(change: (transform: ObjectTransform) => ObjectTransform): void {
    const id = this.selectedId();
    if (id === null) {
      return;
    }
    this.updateObject(id, change);
  }

  private updateObject(id: number, change: (transform: ObjectTransform) => ObjectTransform): void {
    this.objects.update((objects) => {
      return objects.map((object) => {
        if (object.id !== id) {
          return object;
        }
        return { ...object, transform: change(object.transform) };
      });
    });
    this.edited.set(true);
  }

  private load(
    draftId: string | undefined,
    requestId: string | undefined,
    fileId: string | undefined,
  ): void {
    this.loading.set(true);
    this.error.set(null);
    if (draftId) {
      const id = Number(draftId);
      this.slicer.getDrafts().subscribe({
        next: (drafts) => {
          this.filename.set(draftName(drafts, id));
        },
      });
      this.slicer.getDraftScene(id).subscribe({
        next: (scene) => {
          this.open(scene);
        },
        error: (err: unknown) => {
          this.fail(err);
        },
      });
      return;
    }
    if (requestId && fileId) {
      this.requests.get(Number(requestId)).subscribe({
        next: (request) => {
          this.filename.set(fileName(request.files, Number(fileId)));
        },
      });
      this.slicer.getFileScene(Number(requestId), Number(fileId)).subscribe({
        next: (scene) => {
          this.open(scene);
        },
        error: (err: unknown) => {
          this.fail(err);
        },
      });
      return;
    }
    this.fail(null);
  }

  private open(scene: EditorScene): void {
    const read = scene.objects.map(readObject);
    this.shapes = read.map((entry) => {
      return entry.shape;
    });
    this.boundsCache = new BoundsCache(this.shapes);
    this.objects.set(
      scene.objects.map((object, id): EditorObject => {
        const transform = read[id].transform;
        return {
          id,
          buildItem: object.buildItem,
          label: object.name ?? `Object ${id + 1}`,
          plate: object.plate,
          transform,
          original: transform,
        };
      }),
    );
    this.plates.set(scene.plates);
    this.selectedPlate.set(firstPlateWithObjects(scene));
    this.selectedId.set(null);
    this.edited.set(false);
    this.loading.set(false);
    this.scene.set(scene);
  }

  private fail(err: unknown): void {
    this.loading.set(false);
    this.error.set(errorMessage(err, "This file can't be opened in the slicer"));
  }

  private createCanvas(host: HTMLElement, scene: EditorScene): void {
    if (this.canvasRequested) {
      return;
    }
    this.canvasRequested = true;
    if (!this.factory.isAvailable()) {
      this.webGl.set(false);
      return;
    }
    const events: EditorCanvasEvents = {
      selected: (id) => {
        this.selectObject(id);
      },
      moved: (id, x, y) => {
        this.onCanvasMoved(id, x, y);
      },
      facePicked: (id, normal) => {
        this.onFacePicked(id, normal);
      },
    };
    void this.factory.create(host, scene.bed, events).then(
      (canvas) => {
        if (this.destroyed) {
          canvas.dispose();
          return;
        }
        canvas.load(scene, this.shapes);
        this.canvas.set(canvas);
      },
      () => {
        // Loading the 3D code failed (offline?): same message as without WebGL.
        this.webGl.set(false);
      },
    );
  }
}

/** A number typed in a field; a comma counts as decimal point. Null when it isn't one. */
export function parseNumber(value: string): number | null {
  const trimmed = value.trim().replace(',', '.');
  if (trimmed === '') {
    return null;
  }
  const number = Number(trimmed);
  if (!Number.isFinite(number)) {
    return null;
  }
  return number;
}

function toggle(value: boolean): boolean {
  return !value;
}

function firstPlateWithObjects(scene: EditorScene): number {
  const first = scene.plates.find((plate) => {
    return scene.objects.some((object) => {
      return object.plate === plate.index;
    });
  });
  return first?.index ?? scene.plates[0]?.index ?? 1;
}

function draftName(drafts: SlicerDraft[], id: number): string | null {
  const draft = drafts.find((entry) => {
    return entry.id === id;
  });
  return draft?.filename ?? null;
}

function fileName(files: RequestFile[], id: number): string | null {
  const file = files.find((entry) => {
    return entry.id === id;
  });
  if (!file || file.kind !== 'FILE') {
    return null;
  }
  return file.originalFilename;
}
