import { Box3, Euler, MathUtils, Matrix4, Quaternion, Vector3 } from 'three';
import { PreviewBed, PreviewPlate } from '../../../core/models/model-preview.model';
import { SceneObject } from '../../../core/models/web-slicer.model';
import { PartSlot } from './editor-slots';

/** Space between objects when arranging, in mm. */
export const ARRANGE_SPACING = 5;
/** Smallest and largest scale per axis, as a factor. */
export const MIN_SCALE = 0.01;
export const MAX_SCALE = 100;
/** Rounding slack when checking whether an object fits the bed, in mm. */
const FIT_TOLERANCE = 0.01;
const DOWN = new Vector3(0, 0, -1);

export interface Vector {
  x: number;
  y: number;
  z: number;
}

export type Axis = 'x' | 'y' | 'z';

/**
 * How the user placed an object, relative to how the file had it:
 * - `x`, `y`: where the object's centre (of its shape as the file had it) is on the bed (mm);
 * - `rotation`: degrees around x, y and z on top of the file's own rotation;
 * - `scale`: factor per axis of the object, on top of the file's own scale.
 * The height is never stored: objects always rest on the bed.
 */
export interface ObjectTransform {
  x: number;
  y: number;
  rotation: Vector;
  scale: Vector;
}

/** An object as the editor tracks it; `id` is its position in the scene's object list. */
export interface EditorObject {
  id: number;
  buildItem: number;
  /** Copies of one project object share it, and with it their parts' slots (#110). */
  objectId: number;
  /** The filament slot of each of its parts (#110). */
  parts: PartSlot[];
  label: string;
  plate: number;
  transform: ObjectTransform;
  /** As the file placed it, for Reset. */
  original: ObjectTransform;
}

/**
 * The fixed part of an object's placement: its meshes with the file's rotation and scale applied
 * and moved so the centre of their box is at 0, 0, 0 (`base`), the size of that box, and the
 * meshes themselves to measure where it ends up.
 */
export interface ObjectShape {
  base: Matrix4;
  size: Vector3;
  positions: Float32Array[];
}

/** A plate button and the plate's place in the list: "1. Lid", "Plate 2". */
export function plateLabel(plate: PreviewPlate): string {
  if (plate.name) {
    return `${plate.index}. ${plate.name}`;
  }
  return `Plate ${plate.index}`;
}

/** A 3MF transform (row vectors, translation last) as a Three.js matrix (column vectors). */
export function placementMatrix(placement: readonly number[]): Matrix4 {
  const m = placement;
  // prettier-ignore
  return new Matrix4().set(
    m[0], m[3], m[6], m[9],
    m[1], m[4], m[7], m[10],
    m[2], m[5], m[8], m[11],
    0, 0, 0, 1,
  );
}

/** A Three.js matrix as a 3MF transform (row vectors, translation last): {@link placementMatrix} reversed. */
export function placementValues(matrix: Matrix4): number[] {
  const e = matrix.elements;
  return [e[0], e[1], e[2], e[4], e[5], e[6], e[8], e[9], e[10], e[12], e[13], e[14]];
}

/** The fixed shape of an object and the transform that puts it where the file had it. */
export function readObject(object: SceneObject): {
  shape: ObjectShape;
  transform: ObjectTransform;
} {
  const placement = placementMatrix(object.placement);
  const linear = placement.clone().setPosition(0, 0, 0);
  const box = boundsOf(
    object.parts.map((part) => {
      return part.positions;
    }),
    linear,
  );
  const centre = box.getCenter(new Vector3());
  const base = new Matrix4().makeTranslation(-centre.x, -centre.y, -centre.z).multiply(linear);
  const translation = new Vector3().setFromMatrixPosition(placement);
  const transform: ObjectTransform = {
    x: translation.x + centre.x,
    y: translation.y + centre.y,
    rotation: { x: 0, y: 0, z: 0 },
    scale: { x: 1, y: 1, z: 1 },
  };
  const shape: ObjectShape = {
    base,
    size: box.getSize(new Vector3()),
    positions: object.parts.map((part) => {
      return part.positions;
    }),
  };
  return { shape, transform };
}

/** The rotation of a transform as a Three.js Euler (XYZ, radians). */
export function rotationOf(transform: ObjectTransform): Euler {
  return new Euler(
    MathUtils.degToRad(transform.rotation.x),
    MathUtils.degToRad(transform.rotation.y),
    MathUtils.degToRad(transform.rotation.z),
    'XYZ',
  );
}

/** Rotation and scale around the object's centre, moved to x, y; not yet resting on the bed. */
function floatingMatrix(shape: ObjectShape, transform: ObjectTransform): Matrix4 {
  const scale = new Vector3(transform.scale.x, transform.scale.y, transform.scale.z);
  const rotation = new Quaternion().setFromEuler(rotationOf(transform));
  const position = new Vector3(transform.x, transform.y, 0);
  return new Matrix4().compose(position, rotation, scale).multiply(shape.base);
}

/** How far up the object must go to rest on the bed. */
export function liftOf(shape: ObjectShape, transform: ObjectTransform): number {
  return -boundsOf(shape.positions, floatingMatrix(shape, transform)).min.z;
}

/** The matrix that puts the object's meshes where the user placed it, resting on the bed. */
export function restingMatrix(shape: ObjectShape, transform: ObjectTransform): Matrix4 {
  const floating = floatingMatrix(shape, transform);
  const lift = -boundsOf(shape.positions, floating).min.z;
  return new Matrix4().makeTranslation(0, 0, lift).multiply(floating);
}

/** The box the object takes up on the bed. */
export function placedBounds(shape: ObjectShape, transform: ObjectTransform): Box3 {
  return boundsOf(shape.positions, restingMatrix(shape, transform));
}

/** Whether a placed object sticks out of the bed (or above the build height). Without a bed nothing does. */
export function isOutside(bounds: Box3, bed: PreviewBed | null): boolean {
  if (!bed) {
    return false;
  }
  return (
    bounds.min.x < -FIT_TOLERANCE ||
    bounds.min.y < -FIT_TOLERANCE ||
    bounds.max.x > bed.x + FIT_TOLERANCE ||
    bounds.max.y > bed.y + FIT_TOLERANCE ||
    bounds.max.z > bed.z + FIT_TOLERANCE
  );
}

/** The object's size along its own axes, in mm, with its scale. */
export function sizeOf(shape: ObjectShape, transform: ObjectTransform): Vector {
  return {
    x: shape.size.x * transform.scale.x,
    y: shape.size.y * transform.scale.y,
    z: shape.size.z * transform.scale.z,
  };
}

/** An angle in (-180, 180]. */
export function normalizeDegrees(degrees: number): number {
  let result = degrees % 360;
  if (result <= -180) {
    result += 360;
  }
  if (result > 180) {
    result -= 360;
  }
  // Adding 0 turns -0 into 0, which a field would show as "-0".
  return result + 0;
}

/** A scale factor within the allowed range. */
export function clampScale(factor: number): number {
  return Math.min(MAX_SCALE, Math.max(MIN_SCALE, factor));
}

/**
 * Turns the object so the face with this normal (on the bed's axes) points down: that face then
 * lies on the bed. The object keeps its place.
 */
export function layFlat(transform: ObjectTransform, faceNormal: Vector3): ObjectTransform {
  const normal = faceNormal.clone().normalize();
  const turn = new Quaternion().setFromUnitVectors(normal, DOWN);
  const current = new Quaternion().setFromEuler(rotationOf(transform));
  const rotation = new Euler().setFromQuaternion(turn.multiply(current), 'XYZ');
  return {
    ...transform,
    rotation: {
      x: roundAngle(MathUtils.radToDeg(rotation.x)),
      y: roundAngle(MathUtils.radToDeg(rotation.y)),
      z: roundAngle(MathUtils.radToDeg(rotation.z)),
    },
  };
}

/** Where an object's box goes when arranging. */
export interface Footprint {
  id: number;
  bounds: Box3;
}

/**
 * Places the boxes in rows, the deepest first, with {@link ARRANGE_SPACING} between them, and
 * centres the whole on the bed (or on 0, 0 without one). Rows are as wide as the bed; what doesn't
 * fit stays outside, where the editor shows it. Returns how far to move each object.
 */
export function arrange(
  footprints: readonly Footprint[],
  bed: PreviewBed | null,
): Map<number, Vector> {
  const moves = new Map<number, Vector>();
  if (footprints.length === 0) {
    return moves;
  }
  const sorted = [...footprints].sort(byDepthDescending);
  const rowWidth = maximumRowWidth(sorted, bed);
  const targets = new Map<number, { x: number; y: number }>();
  let cursorX = 0;
  let cursorY = 0;
  let rowDepth = 0;
  let widest = 0;
  for (const footprint of sorted) {
    const size = footprint.bounds.getSize(new Vector3());
    if (cursorX > 0 && cursorX + size.x > rowWidth) {
      cursorY += rowDepth + ARRANGE_SPACING;
      cursorX = 0;
      rowDepth = 0;
    }
    targets.set(footprint.id, { x: cursorX + size.x / 2, y: cursorY + size.y / 2 });
    cursorX += size.x + ARRANGE_SPACING;
    widest = Math.max(widest, cursorX - ARRANGE_SPACING);
    rowDepth = Math.max(rowDepth, size.y);
  }
  const depth = cursorY + rowDepth;
  let centreX = 0;
  let centreY = 0;
  if (bed) {
    centreX = bed.x / 2;
    centreY = bed.y / 2;
  }
  for (const footprint of sorted) {
    const target = targets.get(footprint.id);
    if (!target) {
      continue;
    }
    const current = footprint.bounds.getCenter(new Vector3());
    // Rows grow towards the back of the bed (+y), the first row in front.
    moves.set(footprint.id, {
      x: centreX - widest / 2 + target.x - current.x,
      y: centreY - depth / 2 + target.y - current.y,
      z: 0,
    });
  }
  return moves;
}

/**
 * Moves a plate's objects together so the middle of all their boxes is the middle of `bed`: what
 * a plate keeps when the bed changes (another printer, #109). Returns how far to move each object.
 */
export function recentre(footprints: readonly Footprint[], bed: PreviewBed): Map<number, Vector> {
  const moves = new Map<number, Vector>();
  if (footprints.length === 0) {
    return moves;
  }
  const all = new Box3();
  for (const footprint of footprints) {
    all.union(footprint.bounds);
  }
  const centre = all.getCenter(new Vector3());
  for (const footprint of footprints) {
    moves.set(footprint.id, { x: bed.x / 2 - centre.x, y: bed.y / 2 - centre.y, z: 0 });
  }
  return moves;
}

/** A plate after the last one. */
export function addPlate(plates: readonly PreviewPlate[]): PreviewPlate[] {
  const last = plates.reduce(highestIndex, 0);
  return [...plates, { index: last + 1, name: null }];
}

/** Whether a plate may be removed: it must be empty and not the only one. */
export function canRemovePlate(
  plates: readonly PreviewPlate[],
  objects: readonly EditorObject[],
  index: number,
): boolean {
  if (plates.length <= 1) {
    return false;
  }
  return !objects.some((object) => {
    return object.plate === index;
  });
}

/** Removes an empty plate; the plates after it move up one place, with their objects. */
export function removePlate(
  plates: readonly PreviewPlate[],
  objects: readonly EditorObject[],
  index: number,
): { plates: PreviewPlate[]; objects: EditorObject[] } {
  const remaining = plates
    .filter((plate) => {
      return plate.index !== index;
    })
    .map((plate) => {
      return { ...plate, index: shiftedIndex(plate.index, index) };
    });
  const moved = objects.map((object) => {
    return { ...object, plate: shiftedIndex(object.plate, index) };
  });
  return { plates: remaining, objects: moved };
}

/** Renames a plate; an empty name removes it. */
export function renamePlate(
  plates: readonly PreviewPlate[],
  index: number,
  name: string,
): PreviewPlate[] {
  const trimmed = name.trim();
  return plates.map((plate) => {
    if (plate.index !== index) {
      return plate;
    }
    if (trimmed === '') {
      return { ...plate, name: null };
    }
    return { ...plate, name: trimmed };
  });
}

/** The box of all positions after `matrix`. */
function boundsOf(positions: readonly Float32Array[], matrix: Matrix4): Box3 {
  const box = new Box3();
  const point = new Vector3();
  for (const array of positions) {
    for (let i = 0; i + 2 < array.length; i += 3) {
      point.set(array[i], array[i + 1], array[i + 2]).applyMatrix4(matrix);
      box.expandByPoint(point);
    }
  }
  return box;
}

/** Rows as wide as the bed; without a bed about square. */
function maximumRowWidth(footprints: readonly Footprint[], bed: PreviewBed | null): number {
  if (bed) {
    return bed.x;
  }
  const area = footprints.reduce(addFootprintArea, 0);
  return Math.sqrt(area) * 1.5;
}

function addFootprintArea(total: number, footprint: Footprint): number {
  const size = footprint.bounds.getSize(new Vector3());
  return total + (size.x + ARRANGE_SPACING) * (size.y + ARRANGE_SPACING);
}

function byDepthDescending(first: Footprint, second: Footprint): number {
  const firstDepth = first.bounds.max.y - first.bounds.min.y;
  const secondDepth = second.bounds.max.y - second.bounds.min.y;
  return secondDepth - firstDepth;
}

function highestIndex(highest: number, plate: PreviewPlate): number {
  return Math.max(highest, plate.index);
}

function shiftedIndex(plate: number, removed: number): number {
  if (plate > removed) {
    return plate - 1;
  }
  return plate;
}

/** Hundredths of a degree, so lay flat doesn't leave 89.99999999 in the field. */
function roundAngle(degrees: number): number {
  return normalizeDegrees(Math.round(degrees * 100) / 100);
}
