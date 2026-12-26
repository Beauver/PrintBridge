import { Box3, Vector3 } from 'three';
import { cubePart, movedBy } from '../../../../testing/fixtures';
import { SceneObject } from '../../../core/models/web-slicer.model';
import {
  addPlate,
  placementValues,
  recentre,
  ARRANGE_SPACING,
  arrange,
  canRemovePlate,
  clampScale,
  EditorObject,
  isOutside,
  layFlat,
  liftOf,
  normalizeDegrees,
  ObjectTransform,
  placedBounds,
  placementMatrix,
  plateLabel,
  readObject,
  removePlate,
  renamePlate,
  sizeOf,
} from './editor-model';

const BED = { x: 256, y: 256, z: 250 };

function cubeAt(x: number, y: number, z: number, size = 10): SceneObject {
  return {
    buildItem: 0,
    objectId: 1,
    name: null,
    plate: 1,
    placement: movedBy(x, y, z),
    parts: [cubePart(size)],
  };
}

function editorObject(id: number, plate: number): EditorObject {
  const transform: ObjectTransform = {
    x: 0,
    y: 0,
    rotation: { x: 0, y: 0, z: 0 },
    scale: { x: 1, y: 1, z: 1 },
  };
  return {
    id,
    buildItem: id,
    objectId: id,
    parts: [{ part: 1, slot: 1 }],
    label: `Object ${id + 1}`,
    plate,
    transform,
    original: transform,
  };
}

function box(minX: number, minY: number, maxX: number, maxY: number): Box3 {
  return new Box3(new Vector3(minX, minY, 0), new Vector3(maxX, maxY, 10));
}

describe('editor model', () => {
  it('reads a 3MF transform as a matrix for column vectors', () => {
    const matrix = placementMatrix([0, 1, 0, -1, 0, 0, 0, 0, 1, 5, 6, 7]);

    // The x axis goes to +y, the y axis to -x (a quarter turn), then moved by 5, 6, 7.
    const point = new Vector3(1, 0, 0).applyMatrix4(matrix);

    expect(point.x).toBeCloseTo(5);
    expect(point.y).toBeCloseTo(7);
    expect(point.z).toBeCloseTo(7);
  });

  it('starts an object where the file has it, centred on its own shape', () => {
    const { shape, transform } = readObject(cubeAt(100, 100, 0));

    expect(transform).toEqual({
      x: 105,
      y: 105,
      rotation: { x: 0, y: 0, z: 0 },
      scale: { x: 1, y: 1, z: 1 },
    });
    expect(shape.size.toArray()).toEqual([10, 10, 10]);
    const bounds = placedBounds(shape, transform);
    expect(bounds.min.toArray()).toEqual([100, 100, 0]);
    expect(bounds.max.toArray()).toEqual([110, 110, 10]);
  });

  it('keeps the file rotation and scale in the shape', () => {
    const object = cubeAt(0, 0, 0);
    object.placement = [2, 0, 0, 0, 2, 0, 0, 0, 2, 50, 50, 0];

    const { shape, transform } = readObject(object);

    expect(shape.size.toArray()).toEqual([20, 20, 20]);
    expect(transform.x).toBe(60);
  });

  it('always rests objects on the bed', () => {
    const { shape, transform } = readObject(cubeAt(100, 100, 7));

    expect(liftOf(shape, transform)).toBeCloseTo(5);
    expect(placedBounds(shape, transform).min.z).toBeCloseTo(0);

    const rotated = { ...transform, rotation: { x: 45, y: 0, z: 0 } };
    const bounds = placedBounds(shape, rotated);
    expect(bounds.min.z).toBeCloseTo(0);
    // The diagonal of a 10 mm square.
    expect(bounds.max.z).toBeCloseTo(Math.SQRT2 * 10);
  });

  it('scales around the centre', () => {
    const { shape, transform } = readObject(cubeAt(100, 100, 0));
    const scaled = { ...transform, scale: { x: 2, y: 1, z: 3 } };

    const bounds = placedBounds(shape, scaled);

    expect(bounds.min.toArray()).toEqual([95, 100, 0]);
    expect(bounds.max.toArray()).toEqual([115, 110, 30]);
    expect(sizeOf(shape, scaled)).toEqual({ x: 20, y: 10, z: 30 });
  });

  it('knows when an object sticks out of the bed', () => {
    expect(isOutside(new Box3(new Vector3(0, 0, 0), new Vector3(256, 256, 250)), BED)).toBe(false);
    expect(isOutside(new Box3(new Vector3(-1, 0, 0), new Vector3(10, 10, 10)), BED)).toBe(true);
    expect(isOutside(new Box3(new Vector3(0, -1, 0), new Vector3(10, 10, 10)), BED)).toBe(true);
    expect(isOutside(new Box3(new Vector3(250, 0, 0), new Vector3(257, 10, 10)), BED)).toBe(true);
    expect(isOutside(new Box3(new Vector3(0, 250, 0), new Vector3(10, 257, 10)), BED)).toBe(true);
    expect(isOutside(new Box3(new Vector3(0, 0, 0), new Vector3(10, 10, 251)), BED)).toBe(true);
    expect(isOutside(new Box3(new Vector3(-100, 0, 0), new Vector3(10, 10, 10)), null)).toBe(false);
  });

  it('keeps angles between -180 and 180 and scales within range', () => {
    expect(normalizeDegrees(270)).toBe(-90);
    expect(normalizeDegrees(-180)).toBe(180);
    expect(normalizeDegrees(540)).toBe(180);
    expect(normalizeDegrees(45)).toBe(45);
    expect(clampScale(0)).toBe(0.01);
    expect(clampScale(1000)).toBe(100);
    expect(clampScale(1.5)).toBe(1.5);
  });

  it('turns the picked face down to lay it flat', () => {
    const { transform } = readObject(cubeAt(100, 100, 0));

    const onSide = layFlat(transform, new Vector3(1, 0, 0));
    expect(onSide.rotation.x).toBeCloseTo(0);
    expect(onSide.rotation.y).toBeCloseTo(90);
    expect(onSide.rotation.z).toBeCloseTo(0);
    expect(onSide.x).toBe(transform.x);

    const alreadyDown = layFlat(transform, new Vector3(0, 0, -1));
    expect(alreadyDown.rotation).toEqual({ x: 0, y: 0, z: 0 });

    const upsideDown = layFlat(transform, new Vector3(0, 0, 2));
    expect(Math.abs(upsideDown.rotation.x) + Math.abs(upsideDown.rotation.y)).toBeCloseTo(180);
  });

  it('arranges objects in a row centred on the bed', () => {
    const moves = arrange(
      [
        { id: 0, bounds: box(0, 0, 10, 10) },
        { id: 1, bounds: box(200, 200, 220, 220) },
      ],
      BED,
    );

    // 20 + 5 + 10 = 35 wide, 20 deep, around 128, 128: the deepest first.
    const total = 20 + ARRANGE_SPACING + 10;
    expect(moves.get(1)).toEqual({ x: 128 - total / 2 + 10 - 210, y: 118 + 10 - 210, z: 0 });
    expect(moves.get(0)).toEqual({ x: 128 - total / 2 + 25 + 5 - 5, y: 118 + 5 - 5, z: 0 });
  });

  it('starts a new row when the bed is full', () => {
    const narrow = { x: 30, y: 100, z: 100 };
    const moves = arrange(
      [
        { id: 0, bounds: box(0, 0, 20, 20) },
        { id: 1, bounds: box(0, 0, 20, 20) },
      ],
      narrow,
    );

    // Two rows of 20, 5 apart: 45 deep around 50.
    expect(moves.get(0)).toEqual({ x: 15 - 10 + 10 - 10, y: 50 - 22.5 + 10 - 10, z: 0 });
    expect(moves.get(1)).toEqual({ x: 5, y: 27.5 + 25, z: 0 });
  });

  it('arranges around 0, 0 without a bed and does nothing without objects', () => {
    const moves = arrange([{ id: 0, bounds: box(10, 10, 20, 20) }], null);

    expect(moves.get(0)).toEqual({ x: -15, y: -15, z: 0 });
    expect(arrange([], BED).size).toBe(0);
  });

  it('adds, renames and removes plates', () => {
    const plates = [
      { index: 1, name: 'Lid' },
      { index: 2, name: null },
    ];
    expect(addPlate(plates)).toEqual([...plates, { index: 3, name: null }]);
    expect(renamePlate(plates, 2, '  Base ')[1]).toEqual({ index: 2, name: 'Base' });
    expect(renamePlate(plates, 1, '   ')[0]).toEqual({ index: 1, name: null });
    expect(plateLabel(plates[0])).toBe('1. Lid');
    expect(plateLabel(plates[1])).toBe('Plate 2');

    const three = addPlate(plates);
    const objects = [editorObject(0, 1), editorObject(1, 3)];
    expect(canRemovePlate(three, objects, 1)).toBe(false);
    expect(canRemovePlate(three, objects, 2)).toBe(true);
    expect(canRemovePlate([plates[0]], [], 1)).toBe(false);

    const result = removePlate(three, objects, 2);
    expect(result.plates).toEqual([
      { index: 1, name: 'Lid' },
      { index: 2, name: null },
    ]);
    expect(
      result.objects.map((object) => {
        return object.plate;
      }),
    ).toEqual([1, 2]);
  });

  it('turns a matrix back into a 3MF transform', () => {
    const values = [0, 1, 0, -1, 0, 0, 0, 0, 2, 10, 20, 30];
    expect(placementValues(placementMatrix(values))).toEqual(values);
  });

  it('moves a plate as a whole to the middle of a bed', () => {
    const footprints = [
      { id: 0, bounds: new Box3(new Vector3(100, 100, 0), new Vector3(110, 110, 10)) },
      { id: 1, bounds: new Box3(new Vector3(150, 100, 0), new Vector3(170, 120, 20)) },
    ];
    const moves = recentre(footprints, { x: 180, y: 180, z: 180 });
    expect(moves.get(0)).toEqual({ x: -45, y: -20, z: 0 });
    expect(moves.get(1)).toEqual({ x: -45, y: -20, z: 0 });
    expect(recentre([], { x: 180, y: 180, z: 180 }).size).toBe(0);
  });
});
