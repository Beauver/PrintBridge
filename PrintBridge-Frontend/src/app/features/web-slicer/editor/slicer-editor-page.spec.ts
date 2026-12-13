import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { Vector3 } from 'three';
import {
  CUBE_DRAFT,
  CUBE_SCENE,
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
  let canvas: {
    load: ReturnType<typeof vi.fn>;
    show: ReturnType<typeof vi.fn>;
    setLayFlatMode: ReturnType<typeof vi.fn>;
    setBed: ReturnType<typeof vi.fn>;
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
    canvas = {
      load: vi.fn(),
      show: vi.fn(),
      setLayFlatMode: vi.fn(),
      setBed: vi.fn(),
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
    editor['renameCurrentPlate']('Spare');
    expect(editor['currentPlate']()).toEqual({ index: 3, name: 'Spare' });
    expect(editor['canRemoveCurrentPlate']()).toBe(true);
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
    editor['removeCurrentPlate']();
    expect(editor['plates']()).toHaveLength(2);
    editor['moveToPlate']('x');
    expect(editor['selected']()!.plate).toBe(2);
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
});
