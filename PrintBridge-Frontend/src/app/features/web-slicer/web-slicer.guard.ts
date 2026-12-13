import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { map } from 'rxjs';
import { WebSlicerAccessService } from '../../core/web-slicer/web-slicer-access.service';

/** The web slicer's pages (#108) are only reachable while it is available to the user. */
export const webSlicerGuard: CanActivateFn = () => {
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
};
