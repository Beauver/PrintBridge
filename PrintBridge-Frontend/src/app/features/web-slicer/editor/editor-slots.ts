import { SceneObject, SceneSlot } from '../../../core/models/web-slicer.model';
import { SpoolmanFilament } from '../../../core/models/spoolman.model';
import { filamentName } from '../../../shared/format/filament-display';

/** The most filament slots the editor offers; OrcaSlicer's AMS setups go up to 16. */
export const MAX_SLOTS = 16;

/** Materials offered without Spoolman; the file's own types are added to them. */
export const FILAMENT_TYPES: readonly string[] = [
  'PLA',
  'PETG',
  'ABS',
  'ASA',
  'TPU',
  'PA',
  'PC',
  'PVA',
  'HIPS',
];

/** A filament slot as the editor tracks it (#110). */
export interface EditorSlot {
  /** "PLA"; null when unknown. */
  type: string | null;
  /** "#RRGGBB"; null when unknown (drawn neutral, sliced in the profile's colour). */
  color: string | null;
  /** The Spoolman filament chosen for it; null when set by hand or taken from the file. */
  spoolmanFilamentId: number | null;
  /** The Spoolman filament's name, shown in the list; null without one. */
  name: string | null;
}

/** The slot (1-based) one part of an object is printed with. */
export interface PartSlot {
  part: number;
  slot: number;
}

/** The file's slots as the editor starts with them. */
export function readSlots(slots: readonly SceneSlot[]): EditorSlot[] {
  return slots.map((slot) => {
    return { type: slot.type, color: slot.color, spoolmanFilamentId: null, name: null };
  });
}

/** Each part of an object once, in the order of its meshes, with the slot of its first mesh. */
export function readPartSlots(object: SceneObject): PartSlot[] {
  const parts: PartSlot[] = [];
  for (const mesh of object.parts) {
    const known = parts.some((entry) => {
      return entry.part === mesh.part;
    });
    if (!known) {
      parts.push({ part: mesh.part, slot: mesh.slot });
    }
  }
  return parts;
}

/** The slot of a part; slot 1 for a part that isn't listed. */
export function slotOf(parts: readonly PartSlot[], part: number): number {
  return (
    parts.find((entry) => {
      return entry.part === part;
    })?.slot ?? 1
  );
}

/** What decides the colour of one mesh of an object: its part's slot, or its painting's (#121). */
export interface MeshSlot {
  part: number;
  painted: boolean;
  /** Only meaningful when `painted`. */
  paintedSlot: number;
}

/** What decides the colour of each mesh of an object, in the order of its meshes. */
export function readMeshSlots(object: SceneObject): MeshSlot[] {
  return object.parts.map((mesh) => {
    return { part: mesh.part, painted: mesh.painted, paintedSlot: mesh.paintedSlot };
  });
}

/**
 * The colour per mesh of an object: a painted mesh keeps its painting's slot, the others take
 * the slot of their part.
 */
export function meshColors(
  meshes: readonly MeshSlot[],
  parts: readonly PartSlot[],
  slots: readonly EditorSlot[],
): (string | null)[] {
  return meshes.map((mesh) => {
    return slots[slotOfMesh(mesh, parts) - 1]?.color ?? null;
  });
}

function slotOfMesh(mesh: MeshSlot, parts: readonly PartSlot[]): number {
  if (mesh.painted) {
    return mesh.paintedSlot;
  }
  return slotOf(parts, mesh.part);
}

/**
 * The highest slot the file's colour painting uses (#121); 0 without painting. The painting stays
 * in the file as it is, so the slots up to this one must keep their numbers.
 */
export function highestPaintedSlot(objects: readonly SceneObject[]): number {
  let highest = 0;
  for (const object of objects) {
    for (const mesh of object.parts) {
      if (mesh.painted && mesh.paintedSlot > highest) {
        highest = mesh.paintedSlot;
      }
    }
  }
  return highest;
}

/** A slot after the last one, like the last one; unchanged at {@link MAX_SLOTS}. */
export function addSlot(slots: readonly EditorSlot[]): EditorSlot[] {
  if (slots.length >= MAX_SLOTS) {
    return [...slots];
  }
  const last = slots[slots.length - 1] ?? { type: null, color: null };
  return [...slots, { type: last.type, color: last.color, spoolmanFilamentId: null, name: null }];
}

/** Whether a slot (1-based) is used by a part of any object. */
export function isSlotUsed(
  objects: readonly { parts: readonly PartSlot[] }[],
  slot: number,
): boolean {
  return objects.some((object) => {
    return object.parts.some((part) => {
      return part.slot === slot;
    });
  });
}

/**
 * Only an unused slot can be removed, and never the last one. Nor one up to the highest painted
 * slot: the slots after it would move up one number, but the file's painting keeps its numbers.
 */
export function canRemoveSlot(
  slots: readonly EditorSlot[],
  objects: readonly { parts: readonly PartSlot[] }[],
  slot: number,
  paintedUpTo: number,
): boolean {
  if (slots.length <= 1 || slot < 1 || slot > slots.length || slot <= paintedUpTo) {
    return false;
  }
  return !isSlotUsed(objects, slot);
}

/** Removes a slot; the slots after it move up one number, also on the parts that use them. */
export function removeSlot<T extends { parts: readonly PartSlot[] }>(
  slots: readonly EditorSlot[],
  objects: readonly T[],
  slot: number,
): { slots: EditorSlot[]; objects: T[] } {
  return {
    slots: slots.filter((_entry, index) => {
      return index !== slot - 1;
    }),
    objects: objects.map((object) => {
      return {
        ...object,
        parts: object.parts.map((part) => {
          if (part.slot > slot) {
            return { ...part, slot: part.slot - 1 };
          }
          return part;
        }),
      };
    }),
  };
}

/** Sets the slot of one part. */
export function withPartSlot(parts: readonly PartSlot[], part: number, slot: number): PartSlot[] {
  return parts.map((entry) => {
    if (entry.part === part) {
      return { ...entry, slot };
    }
    return entry;
  });
}

/** A slot set to a Spoolman filament: its colour (the first of a multi-colour one) and material. */
export function spoolmanSlot(filament: SpoolmanFilament): EditorSlot {
  return {
    type: filament.material,
    color: filament.color ?? filament.colors[0] ?? null,
    spoolmanFilamentId: filament.id,
    name: filamentName(filament),
  };
}

/** The materials to choose from: the common ones, then those of the slots that aren't among them. */
export function typeOptions(slots: readonly EditorSlot[]): string[] {
  const options = [...FILAMENT_TYPES];
  for (const slot of slots) {
    if (slot.type && !options.includes(slot.type)) {
      options.push(slot.type);
    }
  }
  return options;
}
