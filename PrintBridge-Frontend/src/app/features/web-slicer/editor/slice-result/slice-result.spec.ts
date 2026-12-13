import { TestBed } from '@angular/core/testing';
import { EDITOR_SLICE } from '../../../../../testing/fixtures';
import { filamentTitle, SliceResult } from './slice-result';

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

  it('names the slot, material and grams of a filament', () => {
    expect(filamentTitle({ slot: 2, type: 'PLA', color: '#FF0000', grams: 12.5 })).toBe(
      'Slot 2 · PLA · 12.5 g',
    );
    expect(filamentTitle({ slot: null, type: null, color: null, grams: null })).toBe('');
  });
});
