import { HttpEventType, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { REQUEST, REQUEST_SUMMARY } from '../../../testing/fixtures';
import { PrintRequestsService, UploadEvent } from './print-requests.service';

describe('PrintRequestsService', () => {
  let service: PrintRequestsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(PrintRequestsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('calls the read and delete endpoints', () => {
    service.listOwn().subscribe((list) => {
      expect(list).toEqual([REQUEST_SUMMARY]);
    });
    http.expectOne({ method: 'GET', url: '/api/requests' }).flush([REQUEST_SUMMARY]);

    service.get(4).subscribe((request) => {
      expect(request).toEqual(REQUEST);
    });
    http.expectOne({ method: 'GET', url: '/api/requests/4' }).flush(REQUEST);

    service.uploadConfig().subscribe();
    http
      .expectOne({ method: 'GET', url: '/api/requests/upload-config' })
      .flush({ maxSizeBytes: 1, allowedExtensions: ['stl'] });

    service.delete(4).subscribe();
    http.expectOne({ method: 'DELETE', url: '/api/requests/4' }).flush(null);
  });

  it('lists all requests with status filter and trimmed search', () => {
    service.listAll('OPEN', '  ben ').subscribe();
    const search = http.expectOne((req) => {
      return req.url === '/api/requests/all';
    });
    expect(search.request.params.get('status')).toBe('OPEN');
    expect(search.request.params.get('q')).toBe('ben');
    search.flush([REQUEST_SUMMARY]);

    service.listAll('ALL', ' ').subscribe();
    const all = http.expectOne((req) => {
      return req.url === '/api/requests/all';
    });
    expect(all.request.params.get('status')).toBe('ALL');
    expect(all.request.params.has('q')).toBe(false);
    all.flush([]);
  });

  it('changes status and price', () => {
    service.changeStatus(4, 'DECLINED', 'Too big').subscribe();
    const status = http.expectOne({ method: 'PUT', url: '/api/requests/4/status' });
    expect(status.request.body).toEqual({ status: 'DECLINED', declineReason: 'Too big' });
    status.flush(REQUEST);

    service.changeStatus(4, 'IN_REVIEW').subscribe();
    const review = http.expectOne({ method: 'PUT', url: '/api/requests/4/status' });
    expect(review.request.body).toEqual({ status: 'IN_REVIEW', declineReason: null });
    review.flush(REQUEST);

    service.cancel(4, 'Changed my mind').subscribe();
    const cancel = http.expectOne({ method: 'POST', url: '/api/requests/4/cancel' });
    expect(cancel.request.body).toEqual({ reason: 'Changed my mind' });
    cancel.flush(REQUEST);

    service.changeDetails(4, 'Benchy', '').subscribe();
    const details = http.expectOne({ method: 'PUT', url: '/api/requests/4' });
    expect(details.request.body).toEqual({ name: 'Benchy', description: '' });
    details.flush(REQUEST);

    service.changePrice(4, 12.5).subscribe();
    const price = http.expectOne({ method: 'PUT', url: '/api/requests/4/price' });
    expect(price.request.body).toEqual({ finalPrice: 12.5 });
    price.flush(REQUEST);

    service.changePrice(4, null).subscribe();
    const clear = http.expectOne({ method: 'PUT', url: '/api/requests/4/price' });
    expect(clear.request.body).toEqual({ finalPrice: null });
    clear.flush(REQUEST);

    service.changePaid(4, true).subscribe();
    const paid = http.expectOne({ method: 'PUT', url: '/api/requests/4/paid' });
    expect(paid.request.body).toEqual({ paid: true });
    paid.flush(REQUEST);
  });

  it('changes the status of one item (#61)', () => {
    service.changeItemStatus(4, 7, 'DECLINED', 'Too big').subscribe();
    const declined = http.expectOne({ method: 'PUT', url: '/api/requests/4/files/7/status' });
    expect(declined.request.body).toEqual({ status: 'DECLINED', declineReason: 'Too big' });
    declined.flush(REQUEST);

    service.changeItemStatus(4, 7, 'ACCEPTED').subscribe();
    const accepted = http.expectOne('/api/requests/4/files/7/status');
    expect(accepted.request.body).toEqual({ status: 'ACCEPTED', declineReason: null });
    accepted.flush(REQUEST);
  });

  it('re-slices a file with a chosen setup and loads what the dialog offers (#21)', () => {
    const choice = { printerId: 1, nozzle: 0.2, process: '0.12mm Fine', filament: null };
    service.resliceWith(4, 7, choice).subscribe();
    const custom = http.expectOne({ method: 'POST', url: '/api/requests/4/files/7/reslice' });
    expect(custom.request.body).toEqual(choice);
    custom.flush(REQUEST);

    service.resliceOptions(4, 7).subscribe();
    http.expectOne({ method: 'GET', url: '/api/requests/4/files/7/reslice' }).flush({});
  });

  it('downloads a file as a blob', () => {
    service.downloadFile(4, 7).subscribe((blob) => {
      expect(blob).toBeInstanceOf(Blob);
    });
    const req = http.expectOne({ method: 'GET', url: '/api/requests/4/files/7' });
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['x']));
  });

  it('downloads saved G-code as blobs', () => {
    service.downloadGcode(4, 7, 2).subscribe();
    const plate = http.expectOne({ method: 'GET', url: '/api/requests/4/files/7/gcode/2' });
    expect(plate.request.responseType).toBe('blob');
    plate.flush(new Blob(['G1']));

    service.downloadAllGcode(4, 7).subscribe();
    const zip = http.expectOne({ method: 'GET', url: '/api/requests/4/files/7/gcode.zip' });
    expect(zip.request.responseType).toBe('blob');
    zip.flush(new Blob(['PK']));
  });

  it('uploads as multipart and reports progress then the created request', () => {
    const file = new File(['solid'], 'cube.stl');
    const events: UploadEvent[] = [];
    service
      .create({ name: 'Cube', description: 'Small', first: { kind: 'file', file, quantity: 3 } })
      .subscribe((event) => {
        events.push(event);
      });

    const req = http.expectOne({ method: 'POST', url: '/api/requests' });
    const body = req.request.body as FormData;
    expect(body.get('name')).toBe('Cube');
    expect(body.get('description')).toBe('Small');
    expect(body.get('quantity')).toBe('3');
    expect((body.get('file') as File).name).toBe('cube.stl');
    expect(req.request.reportProgress).toBe(true);

    req.event({ type: HttpEventType.Sent });
    req.event({ type: HttpEventType.UploadProgress, loaded: 50, total: 200 });
    req.event({ type: HttpEventType.UploadProgress, loaded: 5 });
    req.flush(REQUEST);

    expect(events).toEqual([
      { type: 'progress', percent: 25 },
      { type: 'progress', percent: 100 },
      { type: 'done', request: REQUEST },
    ]);
  });

  it('creates a request with a link instead of a file', () => {
    const link = { url: ' https://www.patreon.com/posts/1 ', name: ' Dragon ' };
    service
      .create({ name: 'Dragon', description: '', first: { kind: 'link', link, quantity: 2 } })
      .subscribe();

    const req = http.expectOne({ method: 'POST', url: '/api/requests' });
    const body = req.request.body as FormData;
    expect(body.get('url')).toBe('https://www.patreon.com/posts/1');
    expect(body.get('linkName')).toBe('Dragon');
    expect(body.get('quantity')).toBe('2');
    expect(body.get('file')).toBeNull();
    req.flush(REQUEST);
  });

  it('leaves out an empty link name', () => {
    const link = { url: 'https://example.com/a', name: '  ' };
    service
      .create({ name: 'A', description: '', first: { kind: 'link', link, quantity: 1 } })
      .subscribe();
    const req = http.expectOne('/api/requests');
    expect((req.request.body as FormData).has('linkName')).toBe(false);
    req.flush(REQUEST);
  });

  it('adds a link as JSON', () => {
    service
      .addLink(4, { url: ' https://example.com/a ', name: ' Lid ' }, 3)
      .subscribe((request) => {
        expect(request).toEqual(REQUEST);
      });
    const req = http.expectOne({ method: 'POST', url: '/api/requests/4/links' });
    expect(req.request.body).toEqual({ url: 'https://example.com/a', name: 'Lid', quantity: 3 });
    req.flush(REQUEST);
  });

  it('sends no name for a link without one', () => {
    service.addLink(4, { url: 'https://example.com/a', name: '' }, 1).subscribe();
    const req = http.expectOne('/api/requests/4/links');
    expect(req.request.body).toEqual({ url: 'https://example.com/a', name: null, quantity: 1 });
    req.flush(REQUEST);
  });

  it('reports 0% when the total size is unknown', () => {
    const events: UploadEvent[] = [];
    service
      .create({
        name: 'Empty',
        description: '',
        first: { kind: 'file', file: new File([], 'a.stl'), quantity: 1 },
      })
      .subscribe((event) => {
        events.push(event);
      });
    const req = http.expectOne('/api/requests');
    req.event({ type: HttpEventType.UploadProgress, loaded: 0 });
    req.flush(REQUEST);
    expect(events[0]).toEqual({ type: 'progress', percent: 0 });
  });

  it('adds a file with its quantity and reports progress', () => {
    const events: UploadEvent[] = [];
    service.addFile(4, new File(['solid'], 'lid.stl'), 2).subscribe((event) => {
      events.push(event);
    });
    const req = http.expectOne({ method: 'POST', url: '/api/requests/4/files' });
    const body = req.request.body as FormData;
    expect(body.get('quantity')).toBe('2');
    expect((body.get('file') as File).name).toBe('lid.stl');
    req.event({ type: HttpEventType.UploadProgress, loaded: 1, total: 2 });
    req.flush(REQUEST);
    expect(events).toEqual([
      { type: 'progress', percent: 50 },
      { type: 'done', request: REQUEST },
    ]);
  });

  it('removes a file, changes a quantity and downloads all files', () => {
    service.removeFile(4, 7).subscribe((request) => {
      expect(request).toEqual(REQUEST);
    });
    http.expectOne({ method: 'DELETE', url: '/api/requests/4/files/7' }).flush(REQUEST);

    service.changeQuantity(4, 7, 5).subscribe();
    const quantity = http.expectOne({ method: 'PUT', url: '/api/requests/4/files/7/quantity' });
    expect(quantity.request.body).toEqual({ quantity: 5 });
    quantity.flush(REQUEST);

    const choice = {
      wholeItem: false,
      plateIndex: 1,
      originalType: 'PLA',
      originalColor: '#FFFFFF',
      spoolmanFilamentId: 3,
    };
    service.chooseFilament(4, 7, choice).subscribe();
    const chosen = http.expectOne({ method: 'PUT', url: '/api/requests/4/files/7/filaments' });
    expect(chosen.request.body).toEqual(choice);
    chosen.flush(REQUEST);

    service.removeFilamentChoice(4, 7, 12).subscribe();
    http
      .expectOne({ method: 'DELETE', url: '/api/requests/4/files/7/filaments/12' })
      .flush(REQUEST);

    service.downloadAll(4).subscribe((blob) => {
      expect(blob).toBeInstanceOf(Blob);
    });
    const zip = http.expectOne({ method: 'GET', url: '/api/requests/4/files.zip' });
    expect(zip.request.responseType).toBe('blob');
    zip.flush(new Blob(['zip']));
  });
});
