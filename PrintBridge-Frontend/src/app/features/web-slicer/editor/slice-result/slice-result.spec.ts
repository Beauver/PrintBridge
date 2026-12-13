import { TestBed } from '@angular/core/testing';
import { EDITOR_SLICE } from '../../../../../testing/fixtures';
import { SliceResult } from './slice-result';

describe('SliceResult', () => {
  function create(slice: typeof EDITOR_SLICE | null) {
    const fixture = TestBed.createComponent(SliceResult);
    fixture.componentRef.setInput('slice', slice);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  it('shows the price of one copy', () => {
    const result = create(EDITOR_SLICE);
    expect(result['price']()).toMatch(/^~ .*1[.,]25/);
  });

  it('has no price without one', () => {
    expect(create({ ...EDITOR_SLICE, price: null })['price']()).toBeNull();
    expect(create({ ...EDITOR_SLICE, currency: null })['price']()).toBeNull();
    expect(create(null)['price']()).toBeNull();
  });
});
