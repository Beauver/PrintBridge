import { HttpErrorResponse } from '@angular/common/http';
import { Observable, throwError } from 'rxjs';

/**
 * Binary requests get their error body as bytes too; turn the backend's JSON message back into
 * an object, so `errorMessage` can show it.
 */
export function readErrorBody(error: unknown): Observable<never> {
  if (!(error instanceof HttpErrorResponse) || !(error.error instanceof ArrayBuffer)) {
    return throwError(() => {
      return error;
    });
  }
  let body: unknown = null;
  try {
    body = JSON.parse(new TextDecoder().decode(error.error));
  } catch {
    // Not JSON: keep no body, the caller shows its fallback text.
  }
  const readable = new HttpErrorResponse({
    error: body,
    headers: error.headers,
    status: error.status,
    statusText: error.statusText,
    url: error.url ?? undefined,
  });
  return throwError(() => {
    return readable;
  });
}
