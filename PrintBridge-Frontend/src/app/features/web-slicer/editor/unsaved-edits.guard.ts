import { DOCUMENT } from '@angular/common';
import { inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';

/** A page with edits that would be lost when leaving it. */
export interface HasUnsavedEdits {
  hasUnsavedEdits(): boolean;
}

export const LEAVE_WITH_EDITS = 'Leave the slicer? Your changes to the layout are not saved.';

/** Asks before leaving a page with edits that aren't saved (the editor of #108). */
export const unsavedEditsGuard: CanDeactivateFn<HasUnsavedEdits> = (page) => {
  if (!page.hasUnsavedEdits()) {
    return true;
  }
  const view = inject(DOCUMENT).defaultView;
  if (!view) {
    return true;
  }
  return view.confirm(LEAVE_WITH_EDITS);
};
