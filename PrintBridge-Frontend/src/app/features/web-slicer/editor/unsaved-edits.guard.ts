import { DOCUMENT } from '@angular/common';
import { inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';

/** A page with edits that would be lost when leaving it. */
export interface HasUnsavedEdits {
  hasUnsavedEdits(): boolean;
}

export const LEAVE_WITH_EDITS = 'Leave the slicer? Your changes to the layout are not saved.';

/**
 * Whether the page may be left: asks while it has edits that aren't saved (the editor of #108).
 * Must run in an injection context.
 */
export function mayLeaveWithEdits(page: HasUnsavedEdits): boolean {
  if (!page.hasUnsavedEdits()) {
    return true;
  }
  const view = inject(DOCUMENT).defaultView;
  if (!view) {
    return true;
  }
  return view.confirm(LEAVE_WITH_EDITS);
}

/** Route guard for the pages with edits that would be lost. */
export const unsavedEditsGuard: CanDeactivateFn<HasUnsavedEdits> = mayLeaveWithEdits;
