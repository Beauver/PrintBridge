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
import { Router, RouterLink } from '@angular/router';
import { NgbModal } from '@ng-bootstrap/ng-bootstrap';
import { Subscription, timer } from 'rxjs';
import { Vector3 } from 'three';
import { AuthService } from '../../../core/auth/auth.service';
import { errorMessage } from '../../../core/http/api-error';
import { PreviewBed, PreviewPlate } from '../../../core/models/model-preview.model';
import { PrintRequest, RequestFile } from '../../../core/models/print-request.model';
import {
  EditorLayout,
  EditorScene,
  EditorSlice,
  EditorSliceSettings,
  EditorSource,
  PlacedObject,
  SlicerDraft,
} from '../../../core/models/web-slicer.model';
import { PrintRequestsService } from '../../requests/print-requests.service';
import { SpoolmanFilamentsService } from '../../requests/spoolman-filaments.service';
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
  placementValues,
  plateLabel,
  readObject,
  recentre,
  removePlate,
  renamePlate,
  restingMatrix,
  sizeOf,
  Vector,
} from './editor-model';
import {
  addSlot,
  canRemoveSlot,
  EditorSlot,
  highestPaintedSlot,
  MAX_SLOTS,
  meshColors,
  MeshSlot,
  readMeshSlots,
  readPartSlots,
  readSlots,
  removeSlot,
  withPartSlot,
} from './editor-slots';
import { FilamentSlots, SlotChange } from './filament-slots/filament-slots';
import { SendDialog, sendLabelFor } from './send-dialog/send-dialog';
import {
  parseGcode,
  toolpathColors,
  Toolpaths,
  usedMoveTypes,
  usedTools,
} from './gcode-preview/gcode-toolpaths';
import { LegendEntry, ToolpathColoring, ToolpathControls } from './gcode-preview/toolpath-controls';
import { SliceResult } from './slice-result/slice-result';
import { NEUTRAL_COLOR } from '../../../shared/model-viewer/preview-scene';
import { SliceSettings } from './slice-settings/slice-settings';
import { HasUnsavedEdits } from './unsaved-edits.guard';

/** How often a waiting or running slice is asked for, in ms. */
export const SLICE_POLL_INTERVAL = 2000;

/** A plate button: "1. Lid", greyed out when empty, marked when something sticks out. */
interface PlateOption {
  index: number;
  label: string;
  empty: boolean;
  outside: boolean;
}

/** A part of the selected object with the slot it is printed with. */
interface PartRow {
  part: number;
  label: string;
  slot: number;
  /** The slot's "#RRGGBB"; null while unknown. */
  color: string | null;
}

/** A slot in a part's dropdown: "Slot 1 – #FF0000 · Acme PLA Basic". */
interface SlotOption {
  number: number;
  label: string;
}

/** An object in the list beside the canvas. */
interface ObjectRow {
  id: number;
  label: string;
  outside: boolean;
}

/**
 * The web slicer's editor (#108): one model file, a draft of the Slicer page or a request file,
 * with its plates and objects. Objects are moved, rotated, scaled, laid flat and arranged here,
 * the arrangement is sliced as it is (#109) and sent to PrintBridge as a project (#111).
 */
@Component({
  selector: 'app-slicer-editor-page',
  imports: [RouterLink, SliceSettings, SliceResult, FilamentSlots, ToolpathControls],
  // The Spoolman filaments the slots are picked from (#110), loaded once for the page.
  providers: [SpoolmanFilamentsService],
  templateUrl: './slicer-editor-page.html',
  styleUrl: './slicer-editor-page.css',
})
export class SlicerEditorPage implements HasUnsavedEdits {
  private readonly slicer = inject(WebSlicerService);
  private readonly requests = inject(PrintRequestsService);
  private readonly factory = inject(EDITOR_CANVAS_FACTORY);
  private readonly auth = inject(AuthService);
  private readonly modalService = inject(NgbModal);
  private readonly router = inject(Router);

  /** Route parameters: either a draft, or a request and one of its files. */
  readonly draftId = input<string>();
  readonly requestId = input<string>();
  readonly fileId = input<string>();

  private readonly host = viewChild<ElementRef<HTMLElement>>('host');
  private readonly plateName = viewChild<ElementRef<HTMLInputElement>>('plateName');
  private readonly canvas = signal<EditorCanvasHandle | null>(null);
  private shapes: ObjectShape[] = [];
  /** What colours each mesh, per object (in scene order). */
  private meshSlots: MeshSlot[][] = [];
  private boundsCache = new BoundsCache([]);
  private framedPlate: number | null = null;
  private canvasRequested = false;
  private destroyed = false;
  private readonly edited = signal(false);
  /** Goes up with every change to the arrangement or the slice settings. */
  private readonly version = signal(0);
  private slicedVersion = -1;
  /** The slice settings have reported their first printer. */
  private bedChosen = false;
  private polling: Subscription | null = null;

  protected readonly scene = signal<EditorScene | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly webGl = signal(true);
  protected readonly filename = signal<string | null>(null);
  /** The request of the edited file; null for a draft or while it loads. */
  private readonly request = signal<PrintRequest | null>(null);
  protected readonly objects = signal<EditorObject[]>([]);
  protected readonly plates = signal<PreviewPlate[]>([]);
  protected readonly selectedPlate = signal(1);
  protected readonly selectedId = signal<number | null>(null);
  protected readonly layFlatMode = signal(false);
  /** The plate on screen shows a name field instead of its button. */
  protected readonly renamingPlate = signal(false);
  /** Scaling one axis scales the others along. */
  protected readonly uniformScale = signal(true);
  protected readonly axes: readonly Axis[] = ['x', 'y', 'z'];
  /** The chosen printer's bed; the file's (or none) until the slice settings are loaded. */
  protected readonly bed = signal<PreviewBed | null>(null);
  protected readonly slice = signal<EditorSlice | null>(null);
  protected readonly slicing = signal(false);
  protected readonly sliceError = signal<string | null>(null);
  /** The filament slots (#110); slot 1 first. */
  protected readonly slots = signal<EditorSlot[]>([]);
  /** The highest slot the file's colour painting uses (#121); 0 without painting. */
  protected readonly paintedUpTo = signal(0);
  /** Slots are picked from Spoolman; known once the slice settings are loaded. */
  protected readonly filamentSelection = signal(false);

  /** The file the editor works on, for the slice settings and slicing. */
  protected readonly source = computed((): EditorSource | null => {
    const draftId = this.draftId();
    if (draftId) {
      return { kind: 'draft', draftId: Number(draftId) };
    }
    const requestId = this.requestId();
    const fileId = this.fileId();
    if (requestId && fileId) {
      return { kind: 'requestFile', requestId: Number(requestId), fileId: Number(fileId) };
    }
    return null;
  });

  /**
   * Who may send (#111): everyone for a draft; for a request file whoever may change the request's
   * files, the owner while it is submitted and the admin always (the backend checks the same).
   */
  protected readonly canSend = computed(() => {
    const source = this.source();
    if (!source || this.loading() || this.error()) {
      return false;
    }
    if (source.kind === 'draft') {
      return true;
    }
    const request = this.request();
    return !!request && (this.auth.isAdmin() || request.status === 'SUBMITTED');
  });

  /** What sending does: a draft becomes a request, a request file's project goes back to its request. */
  protected readonly sendLabel = computed(() => {
    return sendLabelFor(this.source());
  });

  /** The G-code preview was asked for (#113); it shows while the slice is finished and up to date. */
  private readonly previewOn = signal(false);
  /** The toolpaths of the plate being previewed. */
  protected readonly toolpaths = signal<{ plate: number; paths: Toolpaths } | null>(null);
  protected readonly previewLoading = signal(false);
  protected readonly previewError = signal<string | null>(null);
  /** The layers 1 to this one are shown. */
  protected readonly previewLayer = signal(0);
  protected readonly coloring = signal<ToolpathColoring>('TYPE');

  /** A finished slice of exactly what is on screen can be previewed. */
  protected readonly previewAvailable = computed(() => {
    return this.slice()?.status === 'DONE' && !this.outdated();
  });

  protected readonly previewing = computed(() => {
    return this.previewOn() && this.previewAvailable();
  });

  /** What the canvas draws instead of the objects; null shows the objects. */
  private readonly toolpathView = computed(() => {
    const toolpaths = this.toolpaths();
    if (!this.previewing() || !toolpaths) {
      return null;
    }
    return {
      positions: toolpaths.paths.positions,
      colors: toolpathColors(toolpaths.paths, this.coloring(), this.slotColors(), NEUTRAL_COLOR),
    };
  });

  private readonly slotColors = computed(() => {
    return this.slots().map(colorOfSlot);
  });

  /** The segments of the layers that are shown. */
  private readonly visibleSegments = computed(() => {
    const toolpaths = this.toolpaths();
    if (!toolpaths) {
      return 0;
    }
    return toolpaths.paths.layers[this.previewLayer() - 1]?.end ?? 0;
  });

  /** "Layer 42 / 180 · 8.40 mm" */
  protected readonly layerLabel = computed(() => {
    const layers = this.toolpaths()?.paths.layers ?? [];
    const layer = layers[this.previewLayer() - 1];
    if (!layer) {
      return 'No layers';
    }
    return `Layer ${this.previewLayer()} / ${layers.length} · ${layer.z.toFixed(2)} mm`;
  });

  protected readonly layerCount = computed(() => {
    return this.toolpaths()?.paths.layers.length ?? 0;
  });

  /** The move types, or the slots, the previewed plate uses. */
  protected readonly legend = computed((): LegendEntry[] => {
    const toolpaths = this.toolpaths();
    if (!toolpaths) {
      return [];
    }
    if (this.coloring() === 'TYPE') {
      return usedMoveTypes(toolpaths.paths).map(legendOfType);
    }
    const colors = this.slotColors();
    return usedTools(toolpaths.paths).map((tool) => {
      return { label: `Slot ${tool + 1}`, color: colors[tool] ?? NEUTRAL_COLOR };
    });
  });

  /** The last slice no longer matches what is on screen. */
  protected readonly outdated = computed(() => {
    return this.slice() !== null && this.version() !== this.slicedVersion;
  });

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
    const bed = this.bed();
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

  protected readonly removePlateTitle = computed(() => {
    if (this.canRemoveCurrentPlate()) {
      return 'Remove plate';
    }
    return 'Only an empty plate can be removed, and not the last one';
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

  /** The slots a part of some object uses. */
  protected readonly usedSlots = computed(() => {
    const used = new Set<number>();
    for (const object of this.objects()) {
      for (const part of object.parts) {
        used.add(part.slot);
      }
    }
    return [...used];
  });

  /** The slots to choose from, with their colour and filament. */
  protected readonly slotOptions = computed((): SlotOption[] => {
    return this.slots().map((slot, index) => {
      return { number: index + 1, label: slotOptionLabel(index + 1, slot) };
    });
  });

  /** The selected object's parts; "Filament" for an object of one part. */
  protected readonly selectedParts = computed((): PartRow[] => {
    const object = this.selected();
    const slots = this.slots();
    if (!object) {
      return [];
    }
    return object.parts.map((part, index) => {
      let label = `Part ${index + 1}`;
      if (object.parts.length === 1) {
        label = 'Filament';
      }
      const slot = slots[part.slot - 1];
      return {
        part: part.part,
        label,
        slot: part.slot,
        color: slot?.color ?? null,
      };
    });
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
      const slots = this.slots();
      if (!canvas) {
        return;
      }
      const entries: CanvasObject[] = objects.map((object) => {
        return {
          object,
          shape: this.shapes[object.id],
          outside: outside.has(object.id),
          colors: meshColors(this.meshSlots[object.id], object.parts, slots),
        };
      });
      const frame = this.framedPlate !== plate;
      this.framedPlate = plate;
      canvas.show(plate, entries, selectedId, frame);
    });
    effect(() => {
      // The name field replaces the plate's button: type straight away.
      const field = this.plateName()?.nativeElement;
      field?.focus();
      field?.select();
    });
    effect(() => {
      const canvas = this.canvas();
      const on = this.layFlatMode();
      canvas?.setLayFlatMode(on);
    });
    effect(() => {
      const canvas = this.canvas();
      const view = this.toolpathView();
      canvas?.showToolpaths(view);
    });
    effect(() => {
      // Also after new toolpaths: they start with every layer drawn.
      const canvas = this.canvas();
      const view = this.toolpathView();
      const segments = this.visibleSegments();
      if (canvas && view) {
        canvas.setToolpathRange(segments);
      }
    });
    effect(() => {
      const canvas = this.canvas();
      const bed = this.bed();
      canvas?.setBed(bed);
    });
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      this.stopPolling();
      this.canvas()?.dispose();
    });
  }

  hasUnsavedEdits(): boolean {
    return this.edited();
  }

  protected selectPlate(index: number): void {
    this.renamingPlate.set(false);
    this.selectedPlate.set(index);
    if (this.selected()?.plate !== index) {
      this.selectedId.set(null);
    }
    if (this.previewing()) {
      this.loadPreview(index);
    }
  }

  /** Preview G-code (#113): shows the selected plate's toolpaths, or the objects again. */
  protected togglePreview(): void {
    if (this.previewing()) {
      this.leavePreview();
      return;
    }
    if (!this.previewAvailable()) {
      return;
    }
    this.layFlatMode.set(false);
    this.previewOn.set(true);
    this.loadPreview(this.selectedPlate());
  }

  protected setPreviewLayer(layer: number): void {
    this.previewLayer.set(layer);
  }

  protected setColoring(coloring: ToolpathColoring): void {
    this.coloring.set(coloring);
  }

  private leavePreview(): void {
    this.previewOn.set(false);
    this.toolpaths.set(null);
    this.previewError.set(null);
    this.previewLoading.set(false);
  }

  private loadPreview(plate: number): void {
    const slice = this.slice();
    this.toolpaths.set(null);
    this.previewError.set(null);
    if (!slice) {
      return;
    }
    const sliced = slice.plates.find((candidate) => {
      return candidate.index === plate;
    });
    if (!sliced) {
      this.previewError.set('Nothing on this plate was sliced.');
      return;
    }
    if (sliced.error) {
      this.previewError.set(`OrcaSlicer refused this plate: ${sliced.error}`);
      return;
    }
    this.previewLoading.set(true);
    this.slicer.getPlateGcode(slice.id, plate).subscribe({
      next: (gcode) => {
        if (!this.isPreviewing(slice.id, plate)) {
          return;
        }
        this.previewLoading.set(false);
        const paths = parseGcode(gcode);
        this.toolpaths.set({ plate, paths });
        this.previewLayer.set(paths.layers.length);
      },
      error: (err: unknown) => {
        if (!this.isPreviewing(slice.id, plate)) {
          return;
        }
        this.previewLoading.set(false);
        this.previewError.set(errorMessage(err, 'Could not load the G-code.'));
      },
    });
  }

  /** Still previewing this plate of this slice: an answer for another one is dropped. */
  private isPreviewing(sliceId: string, plate: number): boolean {
    return this.previewing() && this.slice()?.id === sliceId && this.selectedPlate() === plate;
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
    const moves = arrange(footprints, this.bed());
    if (moves.size === 0) {
      return;
    }
    this.moveObjects(moves);
    this.markEdited();
  }

  /**
   * Another printer was chosen (or the one the settings start with): each plate keeps its layout
   * and moves as a whole to the middle of the new bed. What doesn't fit stays outside, marked.
   * The starting printer isn't an edit of the user's.
   */
  protected onBedChanged(bed: PreviewBed): void {
    const starting = !this.bedChosen;
    this.bedChosen = true;
    const current = this.bed();
    if (current && current.x === bed.x && current.y === bed.y && current.z === bed.z) {
      return;
    }
    this.bed.set(bed);
    if (current === null) {
      // Without a printer the file is centred on 0, 0; there is nothing to keep.
      return;
    }
    const moves = new Map<number, Vector>();
    for (const plate of this.plates()) {
      const footprints: Footprint[] = this.objects()
        .filter((object) => {
          return object.plate === plate.index;
        })
        .map((object) => {
          return { id: object.id, bounds: this.boundsCache.boundsOf(object) };
        });
      for (const [id, move] of recentre(footprints, bed)) {
        moves.set(id, move);
      }
    }
    this.moveObjects(moves);
    if (!starting) {
      this.markEdited();
    }
  }

  /** A slice setting changed: the last result no longer matches. */
  protected onSettingsChanged(): void {
    this.leavePreview();
    this.version.update(increment);
  }

  /** Slices the arrangement as it is on screen; replaces a slice of the user's that is still waiting. */
  protected startSlice(settings: EditorSliceSettings): void {
    const source = this.source();
    if (!source || this.slicing()) {
      return;
    }
    this.leavePreview();
    this.slicing.set(true);
    this.sliceError.set(null);
    const version = this.version();
    this.slicer
      .slice(source, {
        ...settings,
        ...this.layout(),
      })
      .subscribe({
        next: (slice) => {
          this.slicing.set(false);
          this.slicedVersion = version;
          this.showSlice(slice);
        },
        error: (err: unknown) => {
          this.slicing.set(false);
          this.sliceError.set(errorMessage(err, 'Could not start slicing.'));
        },
      });
  }

  protected onFilamentSelection(enabled: boolean): void {
    this.filamentSelection.set(enabled);
  }

  protected addSlot(): void {
    if (this.slots().length >= MAX_SLOTS) {
      return;
    }
    this.slots.set(addSlot(this.slots()));
    this.markEdited();
  }

  /** Removes an unused slot; the slots after it move up one number. */
  protected removeSlot(slot: number): void {
    if (!canRemoveSlot(this.slots(), this.objects(), slot, this.paintedUpTo())) {
      return;
    }
    const result = removeSlot(this.slots(), this.objects(), slot);
    this.slots.set(result.slots);
    this.objects.set(result.objects);
    this.markEdited();
  }

  protected changeSlot(change: SlotChange): void {
    this.slots.update((slots) => {
      return slots.map((slot, index) => {
        if (index === change.slot - 1) {
          return change.value;
        }
        return slot;
      });
    });
    this.markEdited();
  }

  /**
   * Prints a part of the selected object with another slot. Copies of the same project object
   * share their parts' slots, so they change along.
   */
  protected setPartSlot(part: number, value: string): void {
    const slot = Number(value);
    const selected = this.selected();
    if (!selected || !Number.isInteger(slot) || slot < 1 || slot > this.slots().length) {
      return;
    }
    this.objects.update((objects) => {
      return objects.map((object) => {
        if (object.objectId !== selected.objectId) {
          return object;
        }
        return { ...object, parts: withPartSlot(object.parts, part, slot) };
      });
    });
    this.markEdited();
  }

  /** Opens *Create request* / *Save to request*; once sent the request opens (#111). */
  protected openSendDialog(): void {
    const source = this.source();
    if (!source || !this.canSend()) {
      return;
    }
    const modal = this.modalService.open(SendDialog);
    const dialog = modal.componentInstance as SendDialog;
    dialog.prepare(
      source,
      this.filename() ?? 'model',
      this.layout(),
      this.upToDateSliceId(),
      this.outsideIds().size,
    );
    modal.result.then(
      (request: PrintRequest) => {
        // Sent: nothing is lost by leaving.
        this.edited.set(false);
        void this.router.navigate(['/requests', request.id]);
      },
      () => {
        // Dismissed: nothing was sent.
      },
    );
  }

  protected addPlate(): void {
    const plates = addPlate(this.plates());
    this.plates.set(plates);
    this.selectPlate(plates[plates.length - 1].index);
    this.markEdited();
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
    this.markEdited();
  }

  protected startRenamingPlate(): void {
    this.renamingPlate.set(true);
  }

  /** Enter or leaving the field keeps the name (empty = no name); only a changed name is an edit. */
  protected finishRenamingPlate(name: string): void {
    if (!this.renamingPlate()) {
      return;
    }
    this.renamingPlate.set(false);
    const plates = renamePlate(this.plates(), this.selectedPlate(), name);
    const before = this.currentPlate()?.name ?? null;
    const after =
      plates.find((plate) => {
        return plate.index === this.selectedPlate();
      })?.name ?? null;
    if (before === after) {
      return;
    }
    this.plates.set(plates);
    this.markEdited();
  }

  protected cancelRenamingPlate(): void {
    this.renamingPlate.set(false);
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
    this.markEdited();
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
    this.markEdited();
  }

  private markEdited(): void {
    this.leavePreview();
    this.edited.set(true);
    this.version.update(increment);
  }

  private moveObjects(moves: Map<number, Vector>): void {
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
  }

  private layout(): EditorLayout {
    return { plates: this.plates(), objects: this.placedObjects(), slots: this.sliceSlots() };
  }

  private sliceSlots(): EditorLayout['slots'] {
    return this.slots().map((slot) => {
      return { type: slot.type, color: slot.color, spoolmanFilamentId: slot.spoolmanFilamentId };
    });
  }

  /** The finished slice of exactly what is on screen, so it can come along when sending. */
  private upToDateSliceId(): string | null {
    const slice = this.slice();
    if (!slice || slice.status !== 'DONE' || this.outdated()) {
      return null;
    }
    return slice.id;
  }

  /** Every object where it is on screen, as the 3MF transform of its build item. */
  private placedObjects(): PlacedObject[] {
    return this.objects().map((object) => {
      return {
        buildItem: object.buildItem,
        plate: object.plate,
        placement: placementValues(restingMatrix(this.shapes[object.id], object.transform)),
        parts: object.parts.map((part) => {
          return { part: part.part, slot: part.slot };
        }),
      };
    });
  }

  /** Shows a slice and keeps asking for it while it waits or runs. */
  private showSlice(slice: EditorSlice): void {
    this.slice.set(slice);
    this.stopPolling();
    if (slice.status !== 'QUEUED' && slice.status !== 'RUNNING') {
      return;
    }
    this.polling = timer(SLICE_POLL_INTERVAL).subscribe(() => {
      this.slicer.getSlice(slice.id).subscribe({
        next: (latest) => {
          if (this.slice()?.id === latest.id) {
            this.showSlice(latest);
          }
        },
        error: (err: unknown) => {
          this.sliceError.set(errorMessage(err, 'Lost track of the slice.'));
        },
      });
    });
  }

  private stopPolling(): void {
    this.polling?.unsubscribe();
    this.polling = null;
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
          this.request.set(request);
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
    this.meshSlots = scene.objects.map(readMeshSlots);
    this.slots.set(readSlots(scene.slots));
    this.paintedUpTo.set(highestPaintedSlot(scene.objects));
    this.objects.set(
      scene.objects.map((object, id): EditorObject => {
        const transform = read[id].transform;
        return {
          id,
          buildItem: object.buildItem,
          objectId: object.objectId,
          parts: readPartSlots(object),
          label: object.name ?? `Object ${id + 1}`,
          plate: object.plate,
          transform,
          original: transform,
        };
      }),
    );
    this.plates.set(scene.plates);
    this.bed.set(scene.bed);
    this.bedChosen = false;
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

/** "Slot 1 – #FF0000 · Acme PLA Basic"; the material without a Spoolman filament. */
export function slotOptionLabel(number: number, slot: EditorSlot): string {
  const details: string[] = [];
  if (slot.color) {
    details.push(slot.color);
  }
  const filament = slot.name ?? slot.type;
  if (filament) {
    details.push(filament);
  }
  if (details.length === 0) {
    return `Slot ${number} – unknown filament`;
  }
  return `Slot ${number} – ${details.join(' · ')}`;
}

function colorOfSlot(slot: EditorSlot): string | null {
  return slot.color;
}

function legendOfType(style: { label: string; color: string }): LegendEntry {
  return { label: style.label, color: style.color };
}

function increment(value: number): number {
  return value + 1;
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
