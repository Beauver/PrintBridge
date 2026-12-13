import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { errorMessage } from '../../core/http/api-error';
import { EditorScene, SlicerDraft } from '../../core/models/web-slicer.model';
import { CUBE_DRAFT, CUBE_SCENE, encodeScene } from '../../../testing/fixtures';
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
});
