import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { CUBE_DRAFT } from '../../../../testing/fixtures';
import { PrintRequestsService } from '../../requests/print-requests.service';
import { WebSlicerService } from '../web-slicer.service';
import { SlicerPage } from './slicer-page';

describe('SlicerPage', () => {
  const slicer = { getDrafts: vi.fn(), createDraft: vi.fn(), deleteDraft: vi.fn() };
  const requests = { uploadConfig: vi.fn() };
  let navigate: ReturnType<typeof vi.spyOn>;

  function create(): SlicerPage {
    const page = TestBed.createComponent(SlicerPage).componentInstance;
    page.ngOnInit();
    return page;
  }

  function fileInput(file: File | null): HTMLInputElement {
    const input = document.createElement('input');
    input.type = 'file';
    Object.defineProperty(input, 'files', { value: file ? [file] : [] });
    return input;
  }

  beforeEach(() => {
    vi.clearAllMocks();
    slicer.getDrafts.mockReturnValue(of([CUBE_DRAFT]));
    requests.uploadConfig.mockReturnValue(
      of({ maxSizeBytes: 1000, maxFiles: 10, allowedExtensions: ['stl', '3mf'] }),
    );
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: WebSlicerService, useValue: slicer },
        { provide: PrintRequestsService, useValue: requests },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  it('lists the drafts and the allowed files', () => {
    const page = create();

    expect(page['drafts']()).toEqual([CUBE_DRAFT]);
    expect(page['loading']()).toBe(false);
    expect(page['accept']()).toBe('.stl,.3mf');
    expect(page['size'](CUBE_DRAFT)).toBe('2.0 KB');
    expect(page['isFull']()).toBe(false);
  });

  it('is full with three drafts', () => {
    slicer.getDrafts.mockReturnValue(
      of([CUBE_DRAFT, { ...CUBE_DRAFT, id: 6 }, { ...CUBE_DRAFT, id: 7 }]),
    );

    expect(create()['isFull']()).toBe(true);
  });

  it('shows when the drafts cannot be loaded', () => {
    slicer.getDrafts.mockReturnValue(
      throwError(() => {
        return new HttpErrorResponse({
          status: 403,
          error: { message: 'The web slicer is not available' },
        });
      }),
    );

    expect(create()['error']()).toBe('The web slicer is not available');
  });

  it('uploads a chosen file and opens it in the editor', () => {
    const page = create();
    slicer.createDraft.mockReturnValue(of(CUBE_DRAFT));
    const file = new File(['solid'], 'cube.stl');

    page['chooseFile'](fileInput(file));

    expect(slicer.createDraft).toHaveBeenCalledWith(file);
    expect(navigate).toHaveBeenCalledWith(['/slicer/drafts', 5]);
    expect(page['uploading']()).toBe(false);
  });

  it('checks the file before uploading it', () => {
    const page = create();

    page['chooseFile'](fileInput(new File(['x'], 'notes.txt')));
    expect(page['error']()).toBe('Only .stl, .3mf files are allowed');

    page['chooseFile'](fileInput(null));
    expect(slicer.createDraft).not.toHaveBeenCalled();
  });

  it('shows why the backend refused a file', () => {
    const page = create();
    slicer.createDraft.mockReturnValue(
      throwError(() => {
        return new HttpErrorResponse({ status: 409, error: { message: 'Close a draft first' } });
      }),
    );

    page['chooseFile'](fileInput(new File(['solid'], 'cube.stl')));

    expect(page['error']()).toBe('Close a draft first');
    expect(page['uploading']()).toBe(false);
  });

  it('opens and closes drafts', () => {
    const page = create();

    page['open'](CUBE_DRAFT);
    expect(navigate).toHaveBeenCalledWith(['/slicer/drafts', 5]);

    slicer.deleteDraft.mockReturnValue(of(undefined));
    page['close'](CUBE_DRAFT);
    expect(slicer.deleteDraft).toHaveBeenCalledWith(5);
    expect(page['drafts']()).toEqual([]);
  });

  it('keeps a draft that could not be closed', () => {
    const page = create();
    slicer.deleteDraft.mockReturnValue(
      throwError(() => {
        return new HttpErrorResponse({ status: 500 });
      }),
    );

    page['close'](CUBE_DRAFT);

    expect(page['error']()).toBe('Could not close the draft.');
    expect(page['drafts']()).toEqual([CUBE_DRAFT]);
  });
});
