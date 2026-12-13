import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { Vector3 } from 'three';
import { CUBE_DRAFT, CUBE_SCENE, REQUEST } from '../../../../testing/fixtures';
import { PrintRequestsService } from '../../requests/print-requests.service';
import { WebSlicerService } from '../web-slicer.service';
import { EDITOR_CANVAS_FACTORY, EditorCanvasEvents } from './editor-canvas-factory';
import { parseNumber, SlicerEditorPage } from './slicer-editor-page';

describe('SlicerEditorPage', () => {
  const slicer = { getDrafts: vi.fn(), getDraftScene: vi.fn(), getFileScene: vi.fn() };
  const requests = { get: vi.fn() };
  let canvas: {
    load: ReturnType<typeof vi.fn>;
    show: ReturnType<typeof vi.fn>;
    setLayFlatMode: ReturnType<typeof vi.fn>;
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
    requests.get.mockReturnValue(of(REQUEST));
    canvas = { load: vi.fn(), show: vi.fn(), setLayFlatMode: vi.fn(), dispose: vi.fn() };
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
});
