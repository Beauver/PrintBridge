import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { errorMessage } from '../../core/http/api-error';
import { EditorScene, SlicerDraft } from '../../core/models/web-slicer.model';
import {
  CUBE_DRAFT,
  CUBE_SCENE,
  EDITOR_SLICE,
  EDITOR_SLICE_OPTIONS,
  REQUEST,
  encodeScene,
  SLICER_PROFILES,
} from '../../../testing/fixtures';
import { WebSlicerService } from './web-slicer.service';

describe('WebSlicerService', () => {
  let service: WebSlicerService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(WebSlicerService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('lists, creates and closes drafts', () => {
    let drafts: SlicerDraft[] = [];
    service.getDrafts().subscribe((loaded) => {
      drafts = loaded;
    });
    http.expectOne({ method: 'GET', url: '/api/web-slicer/drafts' }).flush([CUBE_DRAFT]);
    expect(drafts).toEqual([CUBE_DRAFT]);

    const file = new File(['solid'], 'cube.stl');
    let created: SlicerDraft | null = null;
    service.createDraft(file).subscribe((draft) => {
      created = draft;
    });
    const upload = http.expectOne({ method: 'POST', url: '/api/web-slicer/drafts' });
    expect((upload.request.body as FormData).get('file')).toBeInstanceOf(File);
    upload.flush(CUBE_DRAFT);
    expect(created).toEqual(CUBE_DRAFT);

    service.deleteDraft(5).subscribe();
    http.expectOne({ method: 'DELETE', url: '/api/web-slicer/drafts/5' }).flush(null);
  });

  it('loads and decodes the scenes of a draft and of a request file', () => {
    let draftScene: EditorScene | null = null;
    service.getDraftScene(5).subscribe((scene) => {
      draftScene = scene;
    });
    const draftRequest = http.expectOne('/api/web-slicer/drafts/5/scene');
    expect(draftRequest.request.responseType).toBe('arraybuffer');
    draftRequest.flush(encodeScene(CUBE_SCENE));
    expect(draftScene!.objects).toHaveLength(2);

    let fileScene: EditorScene | null = null;
    service.getFileScene(4, 7).subscribe((scene) => {
      fileScene = scene;
    });
    http.expectOne('/api/web-slicer/requests/4/files/7/scene').flush(encodeScene(CUBE_SCENE));
    expect(fileScene!.plates).toEqual(CUBE_SCENE.plates);
  });

  it("passes on the backend's message when a scene can't be loaded", () => {
    let message: string | null = null;
    service.getDraftScene(5).subscribe({
      error: (err: unknown) => {
        message = errorMessage(err, 'fallback');
      },
    });
    const body = new TextEncoder().encode(
      '{"message":"This model is too detailed for the slicer"}',
    );
    const buffer = new ArrayBuffer(body.length);
    new Uint8Array(buffer).set(body);
    http
      .expectOne('/api/web-slicer/drafts/5/scene')
      .flush(buffer, { status: 422, statusText: 'Unprocessable' });

    expect(message).toBe('This model is too detailed for the slicer');
  });

  it('asks for slice options of a draft or a request file', () => {
    service.getSliceOptions({ kind: 'draft', draftId: 5 }).subscribe();
    http.expectOne('/api/web-slicer/drafts/5/slice-options').flush(EDITOR_SLICE_OPTIONS);

    service.getSliceOptions({ kind: 'requestFile', requestId: 1, fileId: 7 }).subscribe();
    http.expectOne('/api/web-slicer/requests/1/files/7/slice-options').flush(EDITOR_SLICE_OPTIONS);
  });

  it('asks for profiles and the overrides of a process', () => {
    service.getProfiles(1, 0.4).subscribe();
    http.expectOne('/api/web-slicer/profiles?printerId=1&nozzle=0.4').flush(SLICER_PROFILES);

    service.getProcessOverrides('0.20mm Standard').subscribe();
    http
      .expectOne((request) => {
        return (
          request.url === '/api/web-slicer/process-overrides' &&
          request.params.get('process') === '0.20mm Standard'
        );
      })
      .flush({ infill: 15, wallLoops: 2, supports: false });
  });

  it('starts a slice and follows it', () => {
    const request = {
      ...EDITOR_SLICE_OPTIONS.start,
      overrides: { infill: 15, wallLoops: 2, supports: false },
      plates: CUBE_SCENE.plates,
      objects: [
        {
          buildItem: 0,
          plate: 1,
          placement: CUBE_SCENE.objects[0].placement,
          parts: [{ part: 1, slot: 1 }],
        },
      ],
      slots: [{ type: 'PLA', color: '#FF0000', spoolmanFilamentId: null }],
    };
    service.slice({ kind: 'requestFile', requestId: 1, fileId: 7 }, request).subscribe();
    const post = http.expectOne({
      method: 'POST',
      url: '/api/web-slicer/requests/1/files/7/slices',
    });
    expect(post.request.body).toEqual(request);
    post.flush(EDITOR_SLICE);

    service.getSlice(EDITOR_SLICE.id).subscribe();
    http.expectOne(`/api/web-slicer/slices/${EDITOR_SLICE.id}`).flush(EDITOR_SLICE);
  });

  it('loads the G-code of a plate of a slice as text', () => {
    service.getPlateGcode('abc', 2).subscribe((gcode) => {
      expect(gcode).toBe(';LAYER_CHANGE');
    });
    const get = http.expectOne({ method: 'GET', url: '/api/web-slicer/slices/abc/plates/2/gcode' });
    expect(get.request.responseType).toBe('text');
    get.flush(';LAYER_CHANGE');
  });

  it('sends a draft or a request file to PrintBridge', () => {
    const layout = { plates: CUBE_SCENE.plates, objects: [], slots: [] };
    const draft = { name: 'Cube', description: null, quantity: 1, layout, sliceId: null };
    service.sendDraft(5, draft).subscribe();
    const draftPost = http.expectOne({ method: 'POST', url: '/api/web-slicer/drafts/5/send' });
    expect(draftPost.request.body).toEqual(draft);
    draftPost.flush(REQUEST);

    const file = { mode: 'REPLACE_FILE' as const, layout, sliceId: 'abc' };
    service.sendFile(1, 7, file).subscribe();
    const filePost = http.expectOne({
      method: 'POST',
      url: '/api/web-slicer/requests/1/files/7/send',
    });
    expect(filePost.request.body).toEqual(file);
    filePost.flush(REQUEST);
  });
});
