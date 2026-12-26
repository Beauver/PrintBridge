import { DatePipe } from '@angular/common';
import { Component, inject, OnInit, signal } from '@angular/core';
import { Router } from '@angular/router';
import { errorMessage } from '../../../core/http/api-error';
import { UploadConfig } from '../../../core/models/print-request.model';
import { SlicerDraft } from '../../../core/models/web-slicer.model';
import { formatBytes } from '../../../shared/format/print-request-display';
import { PrintRequestsService } from '../../requests/print-requests.service';
import { checkFile, dotted, FALLBACK_CONFIG } from '../../requests/upload-checks';
import { WebSlicerService } from '../web-slicer.service';

/** Same limit as the backend. */
export const MAX_DRAFTS = 3;

/**
 * The Slicer page (#108): open a model file in the editor. The file is uploaded as a draft, which
 * stays for 24 hours so it can be opened again; the user's open drafts are listed here.
 */
@Component({
  selector: 'app-slicer-page',
  imports: [DatePipe],
  templateUrl: './slicer-page.html',
})
export class SlicerPage implements OnInit {
  private readonly slicer = inject(WebSlicerService);
  private readonly requests = inject(PrintRequestsService);
  private readonly router = inject(Router);

  protected readonly drafts = signal<SlicerDraft[]>([]);
  protected readonly loading = signal(true);
  protected readonly uploading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly config = signal<UploadConfig>(FALLBACK_CONFIG);
  protected readonly maxDrafts = MAX_DRAFTS;

  ngOnInit(): void {
    this.requests.uploadConfig().subscribe({
      next: (config) => {
        this.config.set(config);
      },
    });
    this.loadDrafts();
  }

  /** The file input's `accept`: ".stl,.3mf". */
  protected accept(): string {
    return dotted(this.config().allowedExtensions).join(',');
  }

  protected size(draft: SlicerDraft): string {
    return formatBytes(draft.sizeBytes);
  }

  protected isFull(): boolean {
    return this.drafts().length >= MAX_DRAFTS;
  }

  /** Uploads the chosen file as a draft and opens it in the editor. */
  protected chooseFile(input: HTMLInputElement): void {
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    this.error.set(null);
    const problem = checkFile(file, this.config());
    if (problem) {
      this.error.set(problem);
      return;
    }
    this.uploading.set(true);
    this.slicer.createDraft(file).subscribe({
      next: (draft) => {
        this.uploading.set(false);
        void this.router.navigate(['/slicer/drafts', draft.id]);
      },
      error: (err: unknown) => {
        this.uploading.set(false);
        this.error.set(errorMessage(err, 'Could not open the file.'));
      },
    });
  }

  protected open(draft: SlicerDraft): void {
    void this.router.navigate(['/slicer/drafts', draft.id]);
  }

  /** Closes a draft: its file is deleted. */
  protected close(draft: SlicerDraft): void {
    this.error.set(null);
    this.slicer.deleteDraft(draft.id).subscribe({
      next: () => {
        this.drafts.update((drafts) => {
          return drafts.filter((entry) => {
            return entry.id !== draft.id;
          });
        });
      },
      error: (err: unknown) => {
        this.error.set(errorMessage(err, 'Could not close the draft.'));
      },
    });
  }

  private loadDrafts(): void {
    this.loading.set(true);
    this.slicer.getDrafts().subscribe({
      next: (drafts) => {
        this.loading.set(false);
        this.drafts.set(drafts);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(errorMessage(err, 'Could not load your drafts.'));
      },
    });
  }
}
