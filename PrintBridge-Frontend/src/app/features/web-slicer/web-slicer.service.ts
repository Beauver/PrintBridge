import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { catchError, map, Observable } from 'rxjs';
import { readErrorBody } from '../../core/http/binary-error';
import { PrintRequest } from '../../core/models/print-request.model';
import { SlicerProfiles } from '../../core/models/slicer.model';
import {
  EditorScene,
  EditorSlice,
  EditorSliceOptions,
  EditorSliceRequest,
  EditorSource,
  SendDraftRequest,
  SendFileRequest,
  SliceOverrides,
  SlicerDraft,
} from '../../core/models/web-slicer.model';
import { decodeScene } from '../../shared/model-viewer/scene-decoder';

/**
 * The web slicer's drafts, the scenes the editor loads (#108), slicing from the editor (#109) and
 * sending its project to PrintBridge (#111).
 */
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

  /** What the slice settings offer for the editor's file (#109). */
  getSliceOptions(source: EditorSource): Observable<EditorSliceOptions> {
    return this.http.get<EditorSliceOptions>(`${sourcePath(source)}/slice-options`);
  }

  /** The process and filament profiles of an owned printer and nozzle. */
  getProfiles(printerId: number, nozzle: number): Observable<SlicerProfiles> {
    const params = new HttpParams().set('printerId', printerId).set('nozzle', nozzle);
    return this.http.get<SlicerProfiles>('/api/web-slicer/profiles', { params });
  }

  /** Infill, walls and supports of a process profile, to start the overrides from. */
  getProcessOverrides(process: string): Observable<SliceOverrides> {
    const params = new HttpParams().set('process', process);
    return this.http.get<SliceOverrides>('/api/web-slicer/process-overrides', { params });
  }

  /** Queues the arrangement for slicing; replaces the user's slice that is still waiting. */
  slice(source: EditorSource, request: EditorSliceRequest): Observable<EditorSlice> {
    return this.http.post<EditorSlice>(`${sourcePath(source)}/slices`, request);
  }

  getSlice(id: string): Observable<EditorSlice> {
    return this.http.get<EditorSlice>(`/api/web-slicer/slices/${id}`);
  }

  /** The G-code of one of the editor's plates of a finished slice, for the preview (#113). */
  getPlateGcode(sliceId: string, plate: number): Observable<string> {
    return this.http.get(`/api/web-slicer/slices/${sliceId}/plates/${plate}/gcode`, {
      responseType: 'text',
    });
  }

  /** Sends a draft's project as a new request (#111); the draft is closed. */
  sendDraft(draftId: number, request: SendDraftRequest): Observable<PrintRequest> {
    return this.http.post<PrintRequest>(`/api/web-slicer/drafts/${draftId}/send`, request);
  }

  /** Adds a request file's project to its request, or replaces the file with it (#111). */
  sendFile(requestId: number, fileId: number, request: SendFileRequest): Observable<PrintRequest> {
    return this.http.post<PrintRequest>(
      `/api/web-slicer/requests/${requestId}/files/${fileId}/send`,
      request,
    );
  }
}

function sourcePath(source: EditorSource): string {
  if (source.kind === 'draft') {
    return `/api/web-slicer/drafts/${source.draftId}`;
  }
  return `/api/web-slicer/requests/${source.requestId}/files/${source.fileId}`;
}
