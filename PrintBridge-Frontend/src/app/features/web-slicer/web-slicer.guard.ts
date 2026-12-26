import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { map, Observable } from 'rxjs';
import { WebSlicerAccessService } from '../../core/web-slicer/web-slicer-access.service';

/**
 * Whether the web slicer's pages (#108) may be opened: only while it is available to the user;
 * otherwise the user goes to the start page. Must run in an injection context.
 */
export function mayOpenWebSlicer(): Observable<boolean | UrlTree> {
  const router = inject(Router);
  return inject(WebSlicerAccessService)
    .refresh()
    .pipe(
      map((available) => {
        if (available) {
          return true;
        }
        return router.createUrlTree(['/']);
      }),
    );
}

/** Route guard for the web slicer's pages. */
export const webSlicerGuard: CanActivateFn = mayOpenWebSlicer;
