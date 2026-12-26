import { TestBed } from '@angular/core/testing';
import { provideRouter, UrlTree } from '@angular/router';
import { firstValueFrom, of } from 'rxjs';
import { WebSlicerAccessService } from '../../core/web-slicer/web-slicer-access.service';
import { mayOpenWebSlicer, webSlicerGuard } from './web-slicer.guard';

describe('webSlicerGuard', () => {
  const access = { refresh: vi.fn() };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: WebSlicerAccessService, useValue: access }],
    });
  });

  function run(): Promise<boolean | UrlTree> {
    const result = TestBed.runInInjectionContext(() => {
      return mayOpenWebSlicer();
    });
    return firstValueFrom(result);
  }

  it('is the route guard', () => {
    expect(webSlicerGuard).toBe(mayOpenWebSlicer);
  });

  it('lets the user in while the web slicer is available', async () => {
    access.refresh.mockReturnValue(of(true));

    expect(await run()).toBe(true);
  });

  it('sends the user to the start page otherwise', async () => {
    access.refresh.mockReturnValue(of(false));

    const result = await run();

    expect(result).toBeInstanceOf(UrlTree);
    expect(String(result)).toBe('/');
  });
});
