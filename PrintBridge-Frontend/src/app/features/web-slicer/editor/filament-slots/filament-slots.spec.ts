import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SpoolmanFilament } from '../../../../core/models/spoolman.model';
import { SPOOLMAN_RED } from '../../../../../testing/fixtures';
import { SpoolmanFilamentsService } from '../../../requests/spoolman-filaments.service';
import { EditorSlot, MAX_SLOTS } from '../editor-slots';
import { FilamentSlots, SlotChange, slotLabel } from './filament-slots';

describe('FilamentSlots', () => {
  const RED_PLA: EditorSlot = {
    type: 'PLA',
    color: '#FF0000',
    spoolmanFilamentId: null,
    name: null,
  };
  const UNKNOWN: EditorSlot = { type: null, color: null, spoolmanFilamentId: null, name: null };
  const filamentsService = {
    filaments: signal<SpoolmanFilament[] | null>(null),
    loading: signal(false),
    error: signal<string | null>(null),
    load: vi.fn(),
  };
  let added: number;
  let removed: number[];
  let changes: SlotChange[];

  function create(slots: EditorSlot[], usedSlots: number[] = []): ComponentFixture<FilamentSlots> {
    const fixture = TestBed.createComponent(FilamentSlots);
    fixture.componentRef.setInput('slots', slots);
    fixture.componentRef.setInput('usedSlots', usedSlots);
    fixture.componentInstance.added.subscribe(() => {
      added++;
    });
    fixture.componentInstance.removed.subscribe((slot) => {
      removed.push(slot);
    });
    fixture.componentInstance.slotChanged.subscribe((change) => {
      changes.push(change);
    });
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(() => {
    added = 0;
    removed = [];
    changes = [];
    filamentsService.filaments.set([SPOOLMAN_RED]);
    TestBed.configureTestingModule({
      providers: [{ provide: SpoolmanFilamentsService, useValue: filamentsService }],
    });
  });

  it('lists the slots; only unused ones can be removed', () => {
    const slots = create([RED_PLA, UNKNOWN, RED_PLA], [1]).componentInstance;
    const rows = slots['rows']();

    expect(
      rows.map((row) => {
        return [row.number, row.label, row.removable];
      }),
    ).toEqual([
      [1, 'PLA #FF0000', false],
      [2, 'Unknown filament', true],
      [3, 'PLA #FF0000', true],
    ]);
    expect(rows[0].pickerSlot).toEqual({
      wholeItem: true,
      plateIndex: null,
      originalType: 'PLA',
      originalColor: '#FF0000',
    });

    slots['remove'](rows[0]);
    slots['remove'](rows[1]);
    expect(removed).toEqual([2]);
  });

  it("keeps the slots up to the file's highest painted slot", () => {
    const fixture = create([RED_PLA, UNKNOWN, RED_PLA]);
    fixture.componentRef.setInput('paintedUpTo', 2);
    const rows = fixture.componentInstance['rows']();

    expect(
      rows.map((row) => {
        return row.removable;
      }),
    ).toEqual([false, false, true]);
    expect(rows[1].removeHint).toContain('painting');
    expect(rows[2].removeHint).toBe('Only a slot no part uses can be removed');

    fixture.componentInstance['remove'](rows[1]);
    expect(removed).toEqual([]);
  });

  it('never removes the last slot', () => {
    const slots = create([UNKNOWN]).componentInstance;
    expect(slots['rows']()[0].removable).toBe(false);
  });

  it('adds slots up to the most', () => {
    const slots = create([RED_PLA]).componentInstance;
    slots['add']();
    expect(added).toBe(1);

    const full = create(Array.from({ length: MAX_SLOTS }, () => RED_PLA)).componentInstance;
    expect(full['canAdd']()).toBe(false);
    full['add']();
    expect(added).toBe(1);
  });

  it('sets a material and colour by hand', () => {
    const spoolman = { ...RED_PLA, spoolmanFilamentId: 3, name: 'Acme PLA Basic Red' };
    const slots = create([spoolman, UNKNOWN]).componentInstance;

    expect(slots['colorOf'](UNKNOWN)).toBe('#808080');
    slots['setType'](1, 'PETG');
    slots['setType'](2, '');
    slots['setColor'](2, '#00ff00');

    expect(changes).toEqual([
      { slot: 1, value: { type: 'PETG', color: '#FF0000', spoolmanFilamentId: null, name: null } },
      { slot: 2, value: UNKNOWN },
      { slot: 2, value: { ...UNKNOWN, color: '#00FF00' } },
    ]);
  });

  it('takes a Spoolman filament for a slot', () => {
    const fixture = create([UNKNOWN]);
    fixture.componentRef.setInput('filamentSelection', true);
    fixture.detectChanges();
    const slots = fixture.componentInstance;
    const choice = {
      wholeItem: true,
      plateIndex: null,
      originalType: null,
      originalColor: null,
      spoolmanFilamentId: SPOOLMAN_RED.id,
    };

    slots['onChosen'](1, choice);
    slots['onChosen'](1, { ...choice, spoolmanFilamentId: 999 });

    expect(changes).toEqual([
      {
        slot: 1,
        value: {
          type: SPOOLMAN_RED.material,
          color: SPOOLMAN_RED.color,
          spoolmanFilamentId: SPOOLMAN_RED.id,
          name: slotLabel({ ...UNKNOWN, name: changes[0].value.name }),
        },
      },
    ]);
  });

  it('labels a slot by its filament, else material and colour', () => {
    expect(slotLabel({ ...RED_PLA, name: 'Acme' })).toBe('Acme');
    expect(slotLabel({ ...UNKNOWN, color: '#00FF00' })).toBe('#00FF00');
    expect(slotLabel(UNKNOWN)).toBe('Unknown filament');
  });
});
