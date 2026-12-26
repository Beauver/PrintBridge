import { Component, computed, inject, signal } from '@angular/core';
import { NgbActiveModal } from '@ng-bootstrap/ng-bootstrap';
import { Observable } from 'rxjs';
import { errorMessage } from '../../../../core/http/api-error';
import { PrintRequest } from '../../../../core/models/print-request.model';
import { EditorLayout, EditorSource, SendMode } from '../../../../core/models/web-slicer.model';
import { WebSlicerService } from '../../web-slicer.service';

/** The longest request name and description, as for a new request. */
export const MAX_NAME_LENGTH = 100;
export const MAX_DESCRIPTION_LENGTH = 2000;
export const MAX_QUANTITY = 100;

/**
 * *Create request* / *Save to request* (#111): a draft becomes a new request (name, description, quantity); a
 * request file's project is added to its request or replaces the file. Opened with NgbModal by the
 * editor, which sets the fields right after opening; closes with the request, or is dismissed.
 */
@Component({
  selector: 'app-send-dialog',
  templateUrl: './send-dialog.html',
  styleUrl: './send-dialog.css',
})
export class SendDialog {
  private readonly modal = inject(NgbActiveModal);
  private readonly slicer = inject(WebSlicerService);

  /** Set by the editor right after opening. */
  readonly source = signal<EditorSource | null>(null);
  readonly filename = signal('');
  readonly layout = signal<EditorLayout | null>(null);
  /** The editor's slice of exactly this layout; null when it wasn't sliced or was edited since. */
  readonly sliceId = signal<string | null>(null);
  /** How many objects stick out of the bed. */
  readonly outsideCount = signal(0);

  protected readonly name = signal('');
  protected readonly description = signal('');
  protected readonly quantity = signal<number | null>(1);
  protected readonly mode = signal<SendMode>('ADD_FILE');
  protected readonly sending = signal(false);
  protected readonly sendError = signal<string | null>(null);

  protected readonly maxNameLength = MAX_NAME_LENGTH;
  protected readonly maxDescriptionLength = MAX_DESCRIPTION_LENGTH;

  protected readonly draft = computed(() => {
    return this.source()?.kind === 'draft';
  });

  /** The title, like the editor's button. */
  protected readonly title = computed(() => {
    return sendLabelFor(this.source());
  });

  /** The confirm button: what happens to the request. */
  protected readonly confirmLabel = computed(() => {
    if (this.draft()) {
      return 'Create request';
    }
    return 'Save';
  });

  protected readonly projectName = computed(() => {
    return projectName(this.filename());
  });

  protected readonly canSend = computed(() => {
    if (this.sending() || !this.source() || !this.layout()) {
      return false;
    }
    if (!this.draft()) {
      return true;
    }
    const name = this.name().trim();
    const quantity = this.quantity();
    return (
      name !== '' &&
      name.length <= MAX_NAME_LENGTH &&
      this.description().length <= MAX_DESCRIPTION_LENGTH &&
      quantity !== null &&
      Number.isInteger(quantity) &&
      quantity >= 1 &&
      quantity <= MAX_QUANTITY
    );
  });

  /** Sets what is sent; the request's name starts as the file's name without its extension. */
  prepare(
    source: EditorSource,
    filename: string,
    layout: EditorLayout,
    sliceId: string | null,
    outsideCount: number,
  ): void {
    this.source.set(source);
    this.filename.set(filename);
    this.layout.set(layout);
    this.sliceId.set(sliceId);
    this.outsideCount.set(outsideCount);
    this.name.set(baseName(filename).slice(0, MAX_NAME_LENGTH));
  }

  protected setName(value: string): void {
    this.name.set(value);
  }

  protected setDescription(value: string): void {
    this.description.set(value);
  }

  protected setQuantity(value: string): void {
    const quantity = Number(value);
    if (value.trim() === '' || !Number.isFinite(quantity)) {
      this.quantity.set(null);
      return;
    }
    this.quantity.set(quantity);
  }

  protected setMode(mode: SendMode): void {
    this.mode.set(mode);
  }

  protected send(): void {
    const source = this.source();
    const layout = this.layout();
    if (!this.canSend() || !source || !layout) {
      return;
    }
    this.sending.set(true);
    this.sendError.set(null);
    this.request(source, layout).subscribe({
      next: (request) => {
        this.modal.close(request);
      },
      error: (err: unknown) => {
        this.sending.set(false);
        this.sendError.set(errorMessage(err, 'Could not send the project.'));
      },
    });
  }

  protected cancel(): void {
    this.modal.dismiss();
  }

  private request(source: EditorSource, layout: EditorLayout): Observable<PrintRequest> {
    if (source.kind === 'draft') {
      let description: string | null = this.description().trim();
      if (description === '') {
        description = null;
      }
      return this.slicer.sendDraft(source.draftId, {
        name: this.name().trim(),
        description,
        quantity: this.quantity() ?? 1,
        layout,
        sliceId: this.sliceId(),
      });
    }
    return this.slicer.sendFile(source.requestId, source.fileId, {
      mode: this.mode(),
      layout,
      sliceId: this.sliceId(),
    });
  }
}

/** "part.stl" → "part"; a name without extension stays as it is. */
export function baseName(filename: string): string {
  const dot = filename.lastIndexOf('.');
  if (dot > 0) {
    return filename.slice(0, dot);
  }
  return filename;
}

/** The name the sent project gets: "part.stl" → "part.3mf". */
export function projectName(filename: string): string {
  return `${baseName(filename)}.3mf`;
}

/** "Create request" for a draft, "Save to request" for a request file. */
export function sendLabelFor(source: EditorSource | null): string {
  if (source?.kind === 'requestFile') {
    return 'Save to request';
  }
  return 'Create request';
}
