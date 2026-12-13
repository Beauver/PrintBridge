import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, map, Observable } from 'rxjs';
import { readErrorBody } from '../../core/http/binary-error';
import { EditorScene, SlicerDraft } from '../../core/models/web-slicer.model';
import { decodeScene } from '../../shared/model-viewer/scene-decoder';

/** The web slicer's drafts and the scenes the editor loads (#108). */
@Injectable({ providedIn: 'root' })
export class WebSlicerService {
  private readonly http = inject(HttpClient);

  /** The user's drafts, newest first. */
  getDrafts(): Observable<SlicerDraft[]> {
    return this.http.get<SlicerDraft[]>('/api/web-slicer/drafts');
  }

  /** Uploads a file as a draft; it goes through the same checks as a request upload. */
  createDraft(file: File): Observable<SlicerDraft> {
    const body = new FormData();
    body.append('file', file, file.name);
    return this.http.post<SlicerDraft>('/api/web-slicer/drafts', body);
  }

  deleteDraft(id: number): Observable<void> {
    return this.http.delete<void>(`/api/web-slicer/drafts/${id}`);
  }

  getDraftScene(id: number): Observable<EditorScene> {
    return this.http
      .get(`/api/web-slicer/drafts/${id}/scene`, { responseType: 'arraybuffer' })
      .pipe(map(decodeScene), catchError(readErrorBody));
  }

  getFileScene(requestId: number, fileId: number): Observable<EditorScene> {
    return this.http
      .get(`/api/web-slicer/requests/${requestId}/files/${fileId}/scene`, {
        responseType: 'arraybuffer',
      })
      .pipe(map(decodeScene), catchError(readErrorBody));
  }
}
