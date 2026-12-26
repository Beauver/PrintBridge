import { CUBE_SCENE, cubePart, paintedCubePart, SPOOLMAN_RED } from '../../../../testing/fixtures';
import {
  addSlot,
  canRemoveSlot,
  EditorSlot,
  FILAMENT_TYPES,
  highestPaintedSlot,
  isSlotUsed,
  MeshSlot,
  MAX_SLOTS,
  meshColors,
  readMeshSlots,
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

function unpainted(part: number): MeshSlot {
  return { part, painted: false, paintedSlot: 0 };
}

function painted(part: number, paintedSlot: number): MeshSlot {
  return { part, painted: true, paintedSlot };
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
    const meshes = [unpainted(3), unpainted(3), unpainted(7), unpainted(9)];
    expect(meshColors(meshes, parts, slots)).toEqual([null, null, '#FF0000', '#FF0000']);
    expect(meshColors([unpainted(3)], [{ part: 3, slot: 5 }], slots)).toEqual([null]);
  });

  it('colours painted meshes with their own slot, whatever slot the part has', () => {
    const slots = [slot('PLA', '#FF0000'), slot('PLA', '#00FF00'), slot('PLA', '#0000FF')];
    const meshes = [unpainted(3), painted(3, 3), painted(3, 1)];

    expect(meshColors(meshes, [{ part: 3, slot: 2 }], slots)).toEqual([
      '#00FF00',
      '#0000FF',
      '#FF0000',
    ]);
    expect(meshColors(meshes, [{ part: 3, slot: 1 }], slots)).toEqual([
      '#FF0000',
      '#0000FF',
      '#FF0000',
    ]);
  });

  it('reads what colours each mesh and the highest painted slot', () => {
    const object = {
      ...CUBE_SCENE.objects[0],
      parts: [cubePart(10, 2, 3), paintedCubePart(10, 2, 4, 3)],
    };
    const other = { ...CUBE_SCENE.objects[0], parts: [paintedCubePart(5, 1, 2)] };

    expect(readMeshSlots(object)).toEqual([unpainted(3), painted(3, 4)]);
    expect(highestPaintedSlot([object, other])).toBe(4);
    expect(highestPaintedSlot(CUBE_SCENE.objects)).toBe(0);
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
    expect(canRemoveSlot(slots, objects, 1, 0)).toBe(false);
    expect(canRemoveSlot(slots, objects, 2, 0)).toBe(true);
    expect(canRemoveSlot(slots, objects, 4, 0)).toBe(false);
    expect(canRemoveSlot([slot('PLA', null)], [], 1, 0)).toBe(false);
    // Painting with slot 2 keeps slots 1 and 2 where they are, used or not.
    expect(canRemoveSlot(slots, objects, 2, 2)).toBe(false);
    expect(canRemoveSlot(slots, [], 1, 2)).toBe(false);
    expect(canRemoveSlot(slots, [], 3, 2)).toBe(true);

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
