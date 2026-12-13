import { CUBE_SCENE, cubePart, SPOOLMAN_RED } from '../../../../testing/fixtures';
import {
  addSlot,
  canRemoveSlot,
  EditorSlot,
  FILAMENT_TYPES,
  isSlotUsed,
  MAX_SLOTS,
  meshColors,
  readPartSlots,
  readSlots,
  removeSlot,
  slotOf,
  spoolmanSlot,
  typeOptions,
  withPartSlot,
} from './editor-slots';

function slot(type: string | null, color: string | null): EditorSlot {
  return { type, color, spoolmanFilamentId: null, name: null };
}

describe('editor slots', () => {
  it("reads the file's slots", () => {
    expect(readSlots(CUBE_SCENE.slots)).toEqual([slot('PLA', '#FF0000'), slot(null, null)]);
  });

  it('reads each part once, with the slot of its first mesh', () => {
    const object = {
      ...CUBE_SCENE.objects[0],
      parts: [cubePart(10, 2, 3), cubePart(5, 4, 3), cubePart(5, 1, 7)],
    };

    expect(readPartSlots(object)).toEqual([
      { part: 3, slot: 2 },
      { part: 7, slot: 1 },
    ]);
  });

  it('colours every mesh with the slot of its part', () => {
    const parts = [
      { part: 3, slot: 2 },
      { part: 7, slot: 1 },
    ];
    const slots = [slot('PLA', '#FF0000'), slot('PETG', null)];

    expect(slotOf(parts, 9)).toBe(1);
    expect(meshColors([3, 3, 7, 9], parts, slots)).toEqual([null, null, '#FF0000', '#FF0000']);
    expect(meshColors([3], [{ part: 3, slot: 5 }], slots)).toEqual([null]);
  });

  it('adds slots like the last one, up to the most', () => {
    const slots = addSlot([{ ...slot('PETG', '#00FF00'), spoolmanFilamentId: 4, name: 'Acme' }]);
    expect(slots).toEqual([
      { ...slot('PETG', '#00FF00'), spoolmanFilamentId: 4, name: 'Acme' },
      slot('PETG', '#00FF00'),
    ]);
    expect(addSlot([])).toEqual([slot(null, null)]);

    const full = Array.from({ length: MAX_SLOTS }, () => {
      return slot('PLA', null);
    });
    expect(addSlot(full)).toHaveLength(MAX_SLOTS);
  });

  it('removes only unused slots and renumbers the parts after it', () => {
    const slots = [slot('PLA', '#111111'), slot('PLA', '#222222'), slot('PLA', '#333333')];
    const objects = [
      {
        id: 0,
        parts: [
          { part: 1, slot: 1 },
          { part: 2, slot: 3 },
        ],
      },
    ];

    expect(isSlotUsed(objects, 3)).toBe(true);
    expect(canRemoveSlot(slots, objects, 1)).toBe(false);
    expect(canRemoveSlot(slots, objects, 2)).toBe(true);
    expect(canRemoveSlot(slots, objects, 4)).toBe(false);
    expect(canRemoveSlot([slot('PLA', null)], [], 1)).toBe(false);

    const result = removeSlot(slots, objects, 2);

    expect(result.slots).toEqual([slot('PLA', '#111111'), slot('PLA', '#333333')]);
    expect(result.objects).toEqual([
      {
        id: 0,
        parts: [
          { part: 1, slot: 1 },
          { part: 2, slot: 2 },
        ],
      },
    ]);
  });

  it('sets the slot of one part', () => {
    expect(
      withPartSlot(
        [
          { part: 1, slot: 1 },
          { part: 2, slot: 1 },
        ],
        2,
        3,
      ),
    ).toEqual([
      { part: 1, slot: 1 },
      { part: 2, slot: 3 },
    ]);
  });

  it("takes a Spoolman filament's colour, material and name", () => {
    const filament = SPOOLMAN_RED;
    expect(spoolmanSlot(filament)).toEqual({
      type: filament.material,
      color: filament.color,
      spoolmanFilamentId: filament.id,
      name: expect.any(String),
    });
    const multi = { ...filament, color: null, colors: ['#123456', '#654321'] };
    expect(spoolmanSlot(multi).color).toBe('#123456');
    expect(spoolmanSlot({ ...multi, colors: [] }).color).toBeNull();
  });

  it("offers the common materials plus the slots' own", () => {
    expect(typeOptions([slot('PLA', null), slot('PLA-CF', null), slot(null, null)])).toEqual([
      ...FILAMENT_TYPES,
      'PLA-CF',
    ]);
  });
});
