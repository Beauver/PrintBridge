import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { WebSlicerAccessService } from './web-slicer-access.service';

describe('WebSlicerAccessService', () => {
  let service: WebSlicerAccessService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(WebSlicerAccessService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it('asks the backend whether the web slicer is available', () => {
    let answer: boolean | null = null;
    service.refresh().subscribe((available) => {
      answer = available;
    });

    http.expectOne({ method: 'GET', url: '/api/web-slicer/status' }).flush({ available: true });

    expect(answer).toBe(true);
    expect(service.available()).toBe(true);

    service.clear();
    expect(service.available()).toBe(false);
  });

  it('counts a failure as not available', () => {
    service.refresh().subscribe();
    http.expectOne('/api/web-slicer/status').flush(null, { status: 500, statusText: 'Error' });

    expect(service.available()).toBe(false);
  });
});
