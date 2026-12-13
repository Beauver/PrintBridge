import { HttpClient } from '@angular/common/http';
import { inject, Injectable, signal } from '@angular/core';
import { catchError, map, Observable, of, tap } from 'rxjs';
import { WebSlicerStatus } from '../models/web-slicer.model';

/**
 * Whether the logged-in user may use the web slicer (#108). The navbar, the Model card and the
 * route guard read it; the admin's settings decide it, so it is asked again after a change.
 */
@Injectable({ providedIn: 'root' })
export class WebSlicerAccessService {
  private readonly http = inject(HttpClient);

  private readonly availableState = signal(false);
  readonly available = this.availableState.asReadonly();

  /** Asks the backend; a failure counts as not available. */
  refresh(): Observable<boolean> {
    return this.http.get<WebSlicerStatus>('/api/web-slicer/status').pipe(
      map(isAvailable),
      catchError(() => {
        return of(false);
      }),
      tap((available) => {
        this.availableState.set(available);
      }),
    );
  }

  /** After logging out nothing is available until asked again. */
  clear(): void {
    this.availableState.set(false);
  }
}

function isAvailable(status: WebSlicerStatus): boolean {
  return status.available;
}
