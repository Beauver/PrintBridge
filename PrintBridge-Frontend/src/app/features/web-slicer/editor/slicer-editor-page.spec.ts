import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { NgbModal } from '@ng-bootstrap/ng-bootstrap';
import { signal } from '@angular/core';
import { AuthService } from '../../../core/auth/auth.service';
import { of, Subject, throwError } from 'rxjs';
import { Vector3 } from 'three';
import {
  CUBE_DRAFT,
  CUBE_SCENE,
  cubePart,
  paintedCubePart,
  EDITOR_SLICE,
  EDITOR_SLICE_OPTIONS,
  REQUEST,
  SLICER_PROFILES,
} from '../../../../testing/fixtures';
import { PrintRequestsService } from '../../requests/print-requests.service';
import { WebSlicerService } from '../web-slicer.service';
import { EDITOR_CANVAS_FACTORY, EditorCanvasEvents } from './editor-canvas-factory';
import { EditorSliceSettings } from '../../../core/models/web-slicer.model';
import { parseNumber, SLICE_POLL_INTERVAL, SlicerEditorPage } from './slicer-editor-page';

describe('SlicerEditorPage', () => {
  const slicer = {
    getDrafts: vi.fn(),
    getDraftScene: vi.fn(),
    getFileScene: vi.fn(),
    getSliceOptions: vi.fn(),
    getProfiles: vi.fn(),
    getProcessOverrides: vi.fn(),
    slice: vi.fn(),
    getSlice: vi.fn(),
    getPlateGcode: vi.fn(),
  };
  const settings: EditorSliceSettings = {
    printerId: 1,
    nozzle: 0.4,
    projectSettings: false,
    process: '0.20mm Standard @BBL X1C',
    projectFilaments: false,
    filament: 'Bambu PLA Basic @BBL X1C',
    overrides: { infill: 15, wallLoops: 2, supports: false },
  };
  const requests = { get: vi.fn() };
  const auth = { isAdmin: signal(false) };
  const dialog = { prepare: vi.fn() };
  /**
   * The send dialog's result: the request it sent, or null when it is dismissed. The promise is
   * only made when the dialog opens, so a dismissal no test opens isn't an unhandled rejection.
   */
  let sentRequest: unknown = null;
  const modalService = {
    open: vi.fn().mockImplementation(() => {
      return { componentInstance: dialog, result: dialogResult() };
    }),
  };

  function dialogResult(): Promise<unknown> {
    if (sentRequest === null) {
      return Promise.reject(new Error('dismissed'));
    }
    return Promise.resolve(sentRequest);
  }
  let canvas: {
    load: ReturnType<typeof vi.fn>;
    show: ReturnType<typeof vi.fn>;
    setLayFlatMode: ReturnType<typeof vi.fn>;
    setBed: ReturnType<typeof vi.fn>;
    showToolpaths: ReturnType<typeof vi.fn>;
    setToolpathRange: ReturnType<typeof vi.fn>;
    dispose: ReturnType<typeof vi.fn>;
  };
  let factory: { isAvailable: ReturnType<typeof vi.fn>; create: ReturnType<typeof vi.fn> };
  let events: EditorCanvasEvents | null;

  async function open(inputs: Record<string, string> = { draftId: '5' }) {
    const fixture = TestBed.createComponent(SlicerEditorPage);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function page(fixture: ComponentFixture<SlicerEditorPage>): SlicerEditorPage {
    return fixture.componentInstance;
  }

  beforeEach(() => {
    vi.clearAllMocks();
    events = null;
    slicer.getDrafts.mockReturnValue(of([CUBE_DRAFT]));
    slicer.getDraftScene.mockReturnValue(of(CUBE_SCENE));
    slicer.getFileScene.mockReturnValue(of(CUBE_SCENE));
    slicer.getSliceOptions.mockReturnValue(of(EDITOR_SLICE_OPTIONS));
    slicer.getProfiles.mockReturnValue(of(SLICER_PROFILES));
    slicer.getProcessOverrides.mockReturnValue(of({ infill: 15, wallLoops: 2, supports: false }));
    slicer.slice.mockReturnValue(of(EDITOR_SLICE));
    requests.get.mockReturnValue(of(REQUEST));
    auth.isAdmin.set(false);
    sentRequest = null;
    canvas = {
      load: vi.fn(),
      show: vi.fn(),
      setLayFlatMode: vi.fn(),
      setBed: vi.fn(),
      showToolpaths: vi.fn(),
      setToolpathRange: vi.fn(),
      dispose: vi.fn(),
    };
    factory = {
      isAvailable: vi.fn().mockReturnValue(true),
      create: vi
        .fn()
        .mockImplementation((_host: HTMLElement, _bed: unknown, given: EditorCanvasEvents) => {
          events = given;
          return Promise.resolve(canvas);
        }),
    };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: WebSlicerService, useValue: slicer },
        { provide: PrintRequestsService, useValue: requests },
        { provide: EDITOR_CANVAS_FACTORY, useValue: factory },
        { provide: AuthService, useValue: auth },
        { provide: NgbModal, useValue: modalService },
      ],
    });
  });

  it('opens a draft with its plates and objects', async () => {
    const fixture = await open();
    const editor = page(fixture);

    expect(slicer.getDraftScene).toHaveBeenCalledWith(5);
    expect(editor['filename']()).toBe('cube.3mf');
    expect(editor['loading']()).toBe(false);
    expect(editor['backLink']()).toEqual({ link: ['/slicer'], label: 'Back to the Slicer' });
    expect(editor['plateOptions']()).toEqual([
      { index: 1, label: '1. Lid', empty: false, outside: false },
      { index: 2, label: 'Plate 2', empty: true, outside: false },
    ]);
    expect(editor['plateRows']()).toEqual([
      { id: 0, label: 'Body', outside: false },
      { id: 1, label: 'Object 2', outside: false },
    ]);
    expect(factory.create).toHaveBeenCalledWith(
      expect.any(HTMLElement),
      CUBE_SCENE.bed,
      expect.anything(),
    );
    expect(canvas.load).toHaveBeenCalledWith(CUBE_SCENE, expect.any(Array));
    expect(canvas.show).toHaveBeenLastCalledWith(1, expect.any(Array), null, true);
    expect(editor.hasUnsavedEdits()).toBe(false);
  });

  it('opens a file of a request', async () => {
    const fixture = await open({ requestId: '1', fileId: String(REQUEST.files[0].id) });
    const editor = page(fixture);

    expect(slicer.getFileScene).toHaveBeenCalledWith(1, REQUEST.files[0].id);
    expect(editor['filename']()).toBe('benchy.stl');
    expect(editor['backLink']()).toEqual({ link: ['/requests', 1], label: 'Back to the request' });
  });

  it("shows why a model can't be opened", async () => {
    slicer.getDraftScene.mockReturnValue(
      throwError(() => {
        return new HttpErrorResponse({
          status: 422,
          error: { message: 'This model is too detailed for the slicer' },
        });
      }),
    );

    const editor = page(await open());

    expect(editor['error']()).toBe('This model is too detailed for the slicer');
    expect(page(await open({}))['error']()).toBe("This file can't be opened in the slicer");
  });

  it('moves, rotates and scales the selected object', async () => {
    const editor = page(await open());
    editor['setPosition']('x', '50');
    expect(editor.hasUnsavedEdits()).toBe(false);

    editor['selectObject'](0);
    editor['setPosition']('x', '50');
    editor['setPosition']('y', '60,5');
    editor['setRotation']('z', '270');
    editor['setPosition']('x', 'abc');

    const transform = editor['selected']()!.transform;
    expect(transform.x).toBe(50);
    expect(transform.y).toBe(60.5);
    expect(transform.rotation.z).toBe(-90);
    expect(editor.hasUnsavedEdits()).toBe(true);
  });

  it('scales all axes together while uniform, else one', async () => {
    const editor = page(await open());
    editor['selectObject'](0);

    editor['setScalePercent']('x', '200');
    expect(editor['selected']()!.transform.scale).toEqual({ x: 2, y: 2, z: 2 });
    expect(editor['selectedSize']()).toEqual({ x: 20, y: 20, z: 20 });

    editor['toggleUniformScale']();
    editor['setSize']('z', '5');
    expect(editor['selected']()!.transform.scale).toEqual({ x: 2, y: 2, z: 0.5 });

    editor['setScalePercent']('y', '-5');
    editor['setSize']('y', '0');
    expect(editor['selected']()!.transform.scale.y).toBe(2);
  });

  it('resets an object to where the file had it', async () => {
    const editor = page(await open());
    editor['selectObject'](1);
    const original = editor['selected']()!.transform;

    editor['setRotation']('x', '45');
    editor['reset']();

    expect(editor['selected']()!.transform).toEqual(original);
  });

  it('follows the canvas: selecting, dragging and laying flat', async () => {
    const editor = page(await open());

    events!.selected(1);
    expect(editor['selectedId']()).toBe(1);
    events!.moved(1, 30, 40);
    expect(editor['selected']()!.transform.x).toBe(30);
    expect(editor['selected']()!.transform.y).toBe(40);

    editor['toggleLayFlat']();
    TestBed.tick();
    expect(canvas.setLayFlatMode).toHaveBeenLastCalledWith(true);
    events!.facePicked(0, new Vector3(1, 0, 0));
    expect(editor['selectedId']()).toBe(0);
    expect(editor['selected']()!.transform.rotation.y).toBeCloseTo(90);
    expect(editor['layFlatMode']()).toBe(false);
  });

  it('marks objects that stick out of the bed', async () => {
    const editor = page(await open());
    editor['selectObject'](0);

    editor['setPosition']('x', '-20');

    expect(editor['outsideIds']().has(0)).toBe(true);
    expect(editor['plateOptions']()[0].outside).toBe(true);
    expect(editor['plateRows']()[0].outside).toBe(true);
  });

  it('arranges the objects of the plate on the bed', async () => {
    const editor = page(await open());
    editor['selectObject'](0);
    editor['setPosition']('x', '-20');

    editor['arrangePlate']();

    expect(editor['outsideIds']().size).toBe(0);
    editor['selectPlate'](2);
    editor['arrangePlate']();
    expect(editor['selectedId']()).toBeNull();
  });

  it('adds, renames and removes plates and moves objects between them', async () => {
    const editor = page(await open());

    editor['addPlate']();
    expect(editor['plates']()).toHaveLength(3);
    expect(editor['selectedPlate']()).toBe(3);
    editor['startRenamingPlate']();
    editor['finishRenamingPlate']('Spare');
    expect(editor['currentPlate']()).toEqual({ index: 3, name: 'Spare' });
    expect(editor['canRemoveCurrentPlate']()).toBe(true);
    expect(editor['removePlateTitle']()).toBe('Remove plate');
    editor['removeCurrentPlate']();
    expect(editor['plates']()).toHaveLength(2);
    expect(editor['selectedPlate']()).toBe(2);

    editor['selectPlate'](1);
    editor['selectObject'](1);
    expect(
      editor['otherPlates']().map((plate) => {
        return plate.index;
      }),
    ).toEqual([2]);
    editor['moveToPlate']('2');
    expect(editor['selectedPlate']()).toBe(2);
    expect(editor['plateRows']()).toEqual([{ id: 1, label: 'Object 2', outside: false }]);
    expect(editor['canRemoveCurrentPlate']()).toBe(false);
    expect(editor['removePlateTitle']()).toBe(
      'Only an empty plate can be removed, and not the last one',
    );
    editor['removeCurrentPlate']();
    expect(editor['plates']()).toHaveLength(2);
    editor['moveToPlate']('x');
    expect(editor['selected']()!.plate).toBe(2);
  });

  it('renames the plate on screen in place', async () => {
    const fixture = await open();
    const editor = page(fixture);

    editor['startRenamingPlate']();
    fixture.detectChanges();
    const field = fixture.nativeElement.querySelector('[data-cy="editor-plate-name"]');
    expect(document.activeElement).toBe(field);

    editor['cancelRenamingPlate']();
    expect(editor['renamingPlate']()).toBe(false);
    editor['finishRenamingPlate']('Ignored');
    expect(editor['currentPlate']()!.name).toBe('Lid');

    editor['startRenamingPlate']();
    editor['finishRenamingPlate'](' Lid ');
    expect(editor.hasUnsavedEdits()).toBe(false);

    editor['startRenamingPlate']();
    editor['selectPlate'](2);
    expect(editor['renamingPlate']()).toBe(false);

    editor['startRenamingPlate']();
    editor['finishRenamingPlate']('');
    expect(editor['currentPlate']()).toEqual({ index: 2, name: null });
    expect(editor.hasUnsavedEdits()).toBe(false);

    editor['selectPlate'](1);
    editor['startRenamingPlate']();
    editor['finishRenamingPlate']('');
    expect(editor['currentPlate']()).toEqual({ index: 1, name: null });
    expect(editor.hasUnsavedEdits()).toBe(true);
  });

  it("says when the browser can't show 3D", async () => {
    factory.isAvailable.mockReturnValue(false);

    const editor = page(await open());

    expect(editor['webGl']()).toBe(false);
    expect(factory.create).not.toHaveBeenCalled();
  });

  it('falls back when the 3D code cannot be loaded', async () => {
    factory.create.mockRejectedValue(new Error('offline'));

    const editor = page(await open());

    expect(editor['webGl']()).toBe(false);
  });

  it('frees the canvas when it is left', async () => {
    const fixture = await open();

    fixture.destroy();

    expect(canvas.dispose).toHaveBeenCalled();
  });

  it('reads numbers as typed', () => {
    expect(parseNumber(' 12,5 ')).toBe(12.5);
    expect(parseNumber('')).toBeNull();
    expect(parseNumber('twelve')).toBeNull();
  });

  it('loads the slice settings for the file it opened', async () => {
    const editor = page(await open({ requestId: '1', fileId: '7' }));

    expect(editor['source']()).toEqual({ kind: 'requestFile', requestId: 1, fileId: 7 });
    expect(slicer.getSliceOptions).toHaveBeenCalledWith({
      kind: 'requestFile',
      requestId: 1,
      fileId: 7,
    });
    expect(page(await open({}))['source']()).toBeNull();
  });

  it('moves each plate as a whole to the middle of another bed', async () => {
    const fixture = await open();
    const editor = page(fixture);
    expect(editor['bed']()).toEqual(CUBE_SCENE.bed);
    expect(editor.hasUnsavedEdits()).toBe(false);

    editor['onBedChanged']({ x: 180, y: 180, z: 180 });
    fixture.detectChanges();

    const [body, second] = editor['objects']();
    expect(body.transform.x).toBeCloseTo(60);
    expect(body.transform.y).toBeCloseTo(85);
    expect(second.transform.x).toBeCloseTo(115);
    expect(canvas.setBed).toHaveBeenLastCalledWith({ x: 180, y: 180, z: 180 });
    expect(editor.hasUnsavedEdits()).toBe(true);
  });

  it("doesn't count the printer the settings start with as an edit", async () => {
    slicer.getSliceOptions.mockReturnValue(
      of({ ...EDITOR_SLICE_OPTIONS, start: { ...EDITOR_SLICE_OPTIONS.start, printerId: 2 } }),
    );

    const editor = page(await open());

    expect(editor['bed']()).toEqual({ x: 180, y: 180, z: 180 });
    expect(editor['objects']()[0].transform.x).toBeCloseTo(60);
    expect(editor.hasUnsavedEdits()).toBe(false);
  });

  it('keeps the placement when the file had no bed', async () => {
    slicer.getDraftScene.mockReturnValue(of({ ...CUBE_SCENE, bed: null }));

    const editor = page(await open());

    expect(editor['bed']()).toEqual({ x: 256, y: 256, z: 250 });
    expect(editor['objects']()[0].transform.x).toBe(105);
    expect(editor.hasUnsavedEdits()).toBe(false);
  });

  it('slices the arrangement as it is on screen', async () => {
    const editor = page(await open());

    editor['startSlice'](settings);

    const [source, request] = slicer.slice.mock.calls[0];
    expect(source).toEqual({ kind: 'draft', draftId: 5 });
    expect(request.printerId).toBe(1);
    expect(request.plates).toEqual(CUBE_SCENE.plates);
    expect(request.objects).toHaveLength(2);
    expect(request.objects[0].buildItem).toBe(0);
    expect(request.objects[0].plate).toBe(1);
    expect(request.objects[0].parts).toEqual([{ part: 1, slot: 1 }]);
    expect(request.objects[1].parts).toEqual([{ part: 1, slot: 2 }]);
    expect(request.slots).toEqual([
      { type: 'PLA', color: '#FF0000', spoolmanFilamentId: null },
      { type: null, color: null, spoolmanFilamentId: null },
    ]);
    request.objects[0].placement.forEach((value: number, index: number) => {
      expect(value).toBeCloseTo(CUBE_SCENE.objects[0].placement[index]);
    });
    expect(editor['slice']()).toEqual(EDITOR_SLICE);
    expect(editor['outdated']()).toBe(false);

    editor['onSettingsChanged']();
    expect(editor['outdated']()).toBe(true);
  });

  it('marks the result once the arrangement changes', async () => {
    const editor = page(await open());
    editor['startSlice'](settings);

    editor['addPlate']();

    expect(editor['outdated']()).toBe(true);
  });

  it('asks for a waiting slice until it is done', async () => {
    vi.useFakeTimers();
    try {
      const queued = { ...EDITOR_SLICE, status: 'QUEUED' as const, plates: [] };
      slicer.slice.mockReturnValue(of(queued));
      slicer.getSlice
        .mockReturnValueOnce(of({ ...queued, status: 'RUNNING' as const }))
        .mockReturnValueOnce(of(EDITOR_SLICE));
      const fixture = await open();
      const editor = page(fixture);

      editor['startSlice'](settings);
      expect(editor['slice']()?.status).toBe('QUEUED');
      vi.advanceTimersByTime(SLICE_POLL_INTERVAL);
      expect(editor['slice']()?.status).toBe('RUNNING');
      vi.advanceTimersByTime(SLICE_POLL_INTERVAL);
      expect(editor['slice']()?.status).toBe('DONE');
      vi.advanceTimersByTime(SLICE_POLL_INTERVAL * 3);
      expect(slicer.getSlice).toHaveBeenCalledTimes(2);
      expect(slicer.getSlice).toHaveBeenCalledWith(EDITOR_SLICE.id);
    } finally {
      vi.useRealTimers();
    }
  });

  it('says when a slice is lost or cannot be started', async () => {
    vi.useFakeTimers();
    try {
      slicer.slice.mockReturnValue(of({ ...EDITOR_SLICE, status: 'QUEUED' as const }));
      slicer.getSlice.mockReturnValue(
        throwError(() => {
          return new HttpErrorResponse({ status: 404, error: { message: 'Slice not found' } });
        }),
      );
      const editor = page(await open());
      editor['startSlice'](settings);
      vi.advanceTimersByTime(SLICE_POLL_INTERVAL);
      expect(editor['sliceError']()).toBe('Slice not found');

      slicer.slice.mockReturnValue(
        throwError(() => {
          return new HttpErrorResponse({ status: 429, error: { message: 'Too many slices' } });
        }),
      );
      editor['startSlice'](settings);
      expect(editor['sliceError']()).toBe('Too many slices');
      expect(editor['slicing']()).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('stops asking for a slice when it is left', async () => {
    vi.useFakeTimers();
    try {
      slicer.slice.mockReturnValue(of({ ...EDITOR_SLICE, status: 'QUEUED' as const }));
      const fixture = await open();
      page(fixture)['startSlice'](settings);

      fixture.destroy();
      vi.advanceTimersByTime(SLICE_POLL_INTERVAL * 2);

      expect(slicer.getSlice).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it("colours the objects by their parts' slots", async () => {
    const fixture = await open();
    const editor = page(fixture);

    expect(editor['slots']()).toHaveLength(2);
    const entries = canvas.show.mock.lastCall?.[1];
    expect(entries[0].colors).toEqual(['#FF0000']);
    expect(entries[1].colors).toEqual([null]);

    editor['changeSlot']({
      slot: 2,
      value: { type: 'PETG', color: '#00FF00', spoolmanFilamentId: 4, name: 'Acme' },
    });
    fixture.detectChanges();

    expect(canvas.show.mock.lastCall?.[1][1].colors).toEqual(['#00FF00']);
    expect(editor['slots']()[0].color).toBe('#FF0000');
    expect(editor.hasUnsavedEdits()).toBe(true);
  });

  it('adds slots and removes unused ones, renumbering the parts', async () => {
    const editor = page(await open());
    expect(editor['usedSlots']()).toEqual([1, 2]);

    editor['removeSlot'](1);
    expect(editor['slots']()).toHaveLength(2);

    editor['addSlot']();
    editor['selectObject'](1);
    editor['setPartSlot'](1, '3');
    expect(editor['selectedParts']()).toEqual([
      { part: 1, label: 'Filament', slot: 3, color: null },
    ]);
    expect(editor['slotOptions']()).toEqual([
      { number: 1, label: 'Slot 1 – #FF0000 · PLA' },
      { number: 2, label: 'Slot 2 – unknown filament' },
      { number: 3, label: 'Slot 3 – unknown filament' },
    ]);

    editor['removeSlot'](2);

    expect(editor['slots']()).toHaveLength(2);
    expect(editor['objects']()[1].parts).toEqual([{ part: 1, slot: 2 }]);
  });

  it('colours painted meshes with their own slot and keeps the slots the painting uses', async () => {
    slicer.getDraftScene.mockReturnValue(
      of({
        ...CUBE_SCENE,
        objects: [{ ...CUBE_SCENE.objects[0], parts: [cubePart(10), paintedCubePart(10, 1, 2)] }],
      }),
    );
    const fixture = await open();
    const editor = page(fixture);
    editor['changeSlot']({
      slot: 2,
      value: { type: 'PETG', color: '#00FF00', spoolmanFilamentId: null, name: null },
    });
    editor['addSlot']();
    fixture.detectChanges();

    expect(canvas.show.mock.lastCall?.[1][0].colors).toEqual(['#FF0000', '#00FF00']);
    expect(editor['paintedUpTo']()).toBe(2);

    editor['removeSlot'](2);
    expect(editor['slots']()).toHaveLength(3);
    editor['removeSlot'](3);
    expect(editor['slots']()).toHaveLength(2);

    // A part's new slot doesn't change its painting.
    editor['selectObject'](0);
    editor['setPartSlot'](1, '2');
    fixture.detectChanges();
    expect(canvas.show.mock.lastCall?.[1][0].colors).toEqual(['#00FF00', '#00FF00']);
  });

  it('stops adding slots at the most', async () => {
    const editor = page(await open());
    for (let index = 0; index < 20; index++) {
      editor['addSlot']();
    }
    expect(editor['slots']()).toHaveLength(16);
  });

  it('gives copies of one object the same slots and refuses slots that do not exist', async () => {
    const copies = {
      ...CUBE_SCENE,
      objects: [CUBE_SCENE.objects[0], { ...CUBE_SCENE.objects[0], buildItem: 1 }],
    };
    slicer.getDraftScene.mockReturnValue(of(copies));
    const editor = page(await open());

    editor['setPartSlot'](1, '2');
    expect(editor['objects']()[0].parts[0].slot).toBe(1);

    editor['selectObject'](0);
    editor['setPartSlot'](1, '2');
    editor['setPartSlot'](1, '3');
    editor['setPartSlot'](1, 'x');

    expect(editor['objects']()[0].parts[0].slot).toBe(2);
    expect(editor['objects']()[1].parts[0].slot).toBe(2);
  });

  it('names the parts of an object with several', async () => {
    const parts = {
      ...CUBE_SCENE,
      objects: [
        {
          ...CUBE_SCENE.objects[0],
          parts: [cubePart(10, 1, 4), cubePart(5, 2, 9)],
        },
      ],
    };
    slicer.getDraftScene.mockReturnValue(of(parts));
    const editor = page(await open());

    expect(editor['selectedParts']()).toEqual([]);
    editor['selectObject'](0);

    expect(editor['selectedParts']()).toEqual([
      { part: 4, label: 'Part 1', slot: 1, color: '#FF0000' },
      { part: 9, label: 'Part 2', slot: 2, color: null },
    ]);

    editor['changeSlot']({
      slot: 2,
      value: { type: 'PETG', color: '#00FF00', spoolmanFilamentId: 4, name: 'Acme PETG Green' },
    });
    expect(editor['selectedParts']()[1]).toEqual({
      part: 9,
      label: 'Part 2',
      slot: 2,
      color: '#00FF00',
    });
    expect(editor['slotOptions']()[1].label).toBe('Slot 2 – #00FF00 · Acme PETG Green');
  });

  it('picks slots from Spoolman when the settings say so', async () => {
    const editor = page(await open());
    expect(editor['filamentSelection']()).toBe(false);

    editor['onFilamentSelection'](true);

    expect(editor['filamentSelection']()).toBe(true);
  });

  it('sends a draft with the slice of exactly what is on screen and opens the request', async () => {
    const fixture = await open();
    const editor = page(fixture);
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    expect(editor['canSend']()).toBe(true);
    expect(editor['sendLabel']()).toBe('Create request');
    editor['startSlice'](settings);
    editor['onCanvasMoved'](0, 300, 100);
    sentRequest = REQUEST;

    editor['openSendDialog']();
    await fixture.whenStable();

    const [source, filename, layout, sliceId, outside] = dialog.prepare.mock.calls[0];
    expect(source).toEqual({ kind: 'draft', draftId: 5 });
    expect(filename).toBe('cube.3mf');
    expect(layout.plates).toEqual(CUBE_SCENE.plates);
    expect(layout.objects).toHaveLength(2);
    expect(layout.slots).toHaveLength(2);
    // Moved after slicing: the slice no longer matches.
    expect(sliceId).toBeNull();
    expect(outside).toBe(1);
    expect(editor.hasUnsavedEdits()).toBe(false);
    expect(navigate).toHaveBeenCalledWith(['/requests', REQUEST.id]);
  });

  it('sends the slice along while nothing changed since', async () => {
    const editor = page(await open());
    editor['startSlice'](settings);

    editor['openSendDialog']();

    expect(dialog.prepare.mock.calls[0][3]).toBe(EDITOR_SLICE.id);
  });

  it('keeps the edits when sending is cancelled', async () => {
    const fixture = await open();
    const editor = page(fixture);
    editor['onCanvasMoved'](0, 120, 100);

    editor['openSendDialog']();
    await fixture.whenStable();

    expect(editor.hasUnsavedEdits()).toBe(true);
  });

  it('lets whoever may change the files send a request file', async () => {
    const editor = page(await open({ requestId: '1', fileId: String(REQUEST.files[0].id) }));
    expect(editor['canSend']()).toBe(true);
    expect(editor['sendLabel']()).toBe('Save to request');

    requests.get.mockReturnValue(of({ ...REQUEST, status: 'IN_REVIEW' }));
    const reviewed = page(await open({ requestId: '1', fileId: String(REQUEST.files[0].id) }));
    expect(reviewed['canSend']()).toBe(false);
    reviewed['openSendDialog']();
    expect(modalService.open).not.toHaveBeenCalled();

    auth.isAdmin.set(true);
    expect(reviewed['canSend']()).toBe(true);
  });

  it("can't send what didn't open", async () => {
    slicer.getDraftScene.mockReturnValue(
      throwError(() => {
        return new HttpErrorResponse({ status: 422, error: { message: 'Broken' } });
      }),
    );
    const editor = page(await open());
    expect(editor['canSend']()).toBe(false);
  });

  describe('G-code preview (#113)', () => {
    const GCODE = [
      ';LAYER_CHANGE',
      ';Z:0.2',
      'M83',
      ';TYPE:Outer wall',
      'G1 X10 Y0 E1',
      ';LAYER_CHANGE',
      ';Z:0.4',
      ';TYPE:Support',
      'T1',
      'G1 X10 Y10 Z0.4 E1',
      'G1 X0 Y10 E1',
    ].join('\n');

    beforeEach(() => {
      slicer.getPlateGcode.mockReturnValue(of(GCODE));
    });

    async function sliced() {
      const fixture = await open();
      const editor = page(fixture);
      editor['startSlice'](settings);
      fixture.detectChanges();
      return { fixture, editor };
    }

    it('shows the toolpaths of the selected plate, layer by layer', async () => {
      const { fixture, editor } = await sliced();
      expect(editor['previewAvailable']()).toBe(true);
      editor['selectPlate'](1);

      editor['togglePreview']();
      fixture.detectChanges();

      expect(slicer.getPlateGcode).toHaveBeenCalledWith(EDITOR_SLICE.id, 1);
      expect(editor['previewing']()).toBe(true);
      expect(editor['layerCount']()).toBe(2);
      expect(editor['layerLabel']()).toBe('Layer 2 / 2 · 0.40 mm');
      const view = canvas.showToolpaths.mock.lastCall?.[0];
      expect(view.positions).toHaveLength(18);
      expect(canvas.setToolpathRange).toHaveBeenLastCalledWith(3);
      expect(
        editor['legend']().map((entry) => {
          return entry.label;
        }),
      ).toEqual(['Outer wall', 'Support']);

      editor['setPreviewLayer'](1);
      fixture.detectChanges();
      expect(editor['layerLabel']()).toBe('Layer 1 / 2 · 0.20 mm');
      expect(canvas.setToolpathRange).toHaveBeenLastCalledWith(1);

      editor['setColoring']('FILAMENT');
      fixture.detectChanges();
      expect(editor['legend']()[0].label).toBe('Slot 1');
      expect(editor['legend']()[1].label).toBe('Slot 2');

      editor['togglePreview']();
      fixture.detectChanges();
      expect(editor['previewing']()).toBe(false);
      expect(canvas.showToolpaths).toHaveBeenLastCalledWith(null);
    });

    it('says why a plate has nothing to show', async () => {
      const { fixture, editor } = await sliced();
      editor['selectPlate'](1);
      editor['togglePreview']();

      editor['selectPlate'](2);
      expect(editor['previewError']()).toBe(
        'OrcaSlicer refused this plate: Nothing to print on this plate',
      );
      expect(editor['toolpaths']()).toBeNull();

      editor['plates'].set([...editor['plates'](), { index: 3, name: null }]);
      editor['selectPlate'](3);
      expect(editor['previewError']()).toBe('Nothing on this plate was sliced.');

      slicer.getPlateGcode.mockReturnValue(
        throwError(() => {
          return new HttpErrorResponse({ status: 404, error: { message: 'Slice not found' } });
        }),
      );
      editor['selectPlate'](1);
      fixture.detectChanges();
      expect(editor['previewError']()).toBe('Slice not found');
      expect(editor['layerLabel']()).toBe('No layers');
      expect(editor['legend']()).toEqual([]);
    });

    it('leaves the preview when anything changes', async () => {
      const { fixture, editor } = await sliced();
      editor['togglePreview']();
      expect(editor['previewing']()).toBe(true);

      editor['onCanvasMoved'](0, 120, 100);
      fixture.detectChanges();

      expect(editor['previewing']()).toBe(false);
      expect(editor['previewAvailable']()).toBe(false);
      editor['togglePreview']();
      expect(editor['previewing']()).toBe(false);
    });

    it('drops an answer that comes too late', async () => {
      const { editor } = await sliced();
      const answer = new Subject<string>();
      slicer.getPlateGcode.mockReturnValue(answer);
      editor['togglePreview']();
      editor['onSettingsChanged']();

      answer.next(GCODE);

      expect(editor['toolpaths']()).toBeNull();
      expect(editor['previewLoading']()).toBe(false);
    });
  });
});
