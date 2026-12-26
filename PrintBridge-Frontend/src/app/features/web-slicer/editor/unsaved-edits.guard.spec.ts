import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import {
  HasUnsavedEdits,
  LEAVE_WITH_EDITS,
  mayLeaveWithEdits,
  unsavedEditsGuard,
} from './unsaved-edits.guard';

describe('unsavedEditsGuard', () => {
  const confirm = vi.fn();

  beforeEach(() => {
    confirm.mockReset();
    TestBed.configureTestingModule({
      providers: [{ provide: DOCUMENT, useValue: { defaultView: { confirm } } }],
    });
  });

  function run(edited: boolean): unknown {
    const page: HasUnsavedEdits = {
      hasUnsavedEdits: () => {
        return edited;
      },
    };
    return TestBed.runInInjectionContext(() => {
      return mayLeaveWithEdits(page);
    });
  }

  it('is the route guard', () => {
    expect(unsavedEditsGuard).toBe(mayLeaveWithEdits);
  });

  it('lets the user leave without edits', () => {
    expect(run(false)).toBe(true);
    expect(confirm).not.toHaveBeenCalled();
  });

  it('asks before leaving with edits', () => {
    confirm.mockReturnValue(false);

    expect(run(true)).toBe(false);
    expect(confirm).toHaveBeenCalledWith(LEAVE_WITH_EDITS);
  });
});
