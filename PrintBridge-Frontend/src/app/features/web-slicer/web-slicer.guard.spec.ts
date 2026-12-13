import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  provideRouter,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';
import { firstValueFrom, Observable, of } from 'rxjs';
import { WebSlicerAccessService } from '../../core/web-slicer/web-slicer-access.service';
import { webSlicerGuard } from './web-slicer.guard';

describe('webSlicerGuard', () => {
  const access = { refresh: vi.fn() };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: WebSlicerAccessService, useValue: access }],
    });
  });

  function run(): Promise<boolean | UrlTree> {
    const result = TestBed.runInInjectionContext(() => {
      return webSlicerGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot);
    }) as Observable<boolean | UrlTree>;
    return firstValueFrom(result);
  }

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
