import { CUBE_SCENE } from '../../../../testing/fixtures';
import { BoundsCache } from './bounds-cache';
import { EditorObject, readObject } from './editor-model';

describe('BoundsCache', () => {
  it('works the bounds out again only when the transform changed', () => {
    const { shape, transform } = readObject(CUBE_SCENE.objects[0]);
    const cache = new BoundsCache([shape]);
    const object: EditorObject = {
      id: 0,
      buildItem: 0,
      objectId: 1,
      parts: [{ part: 1, slot: 1 }],
      label: 'Body',
      plate: 1,
      transform,
      original: transform,
    };

    const first = cache.boundsOf(object);
    expect(cache.boundsOf({ ...object })).toBe(first);

    const moved = cache.boundsOf({ ...object, transform: { ...transform, x: transform.x + 10 } });
    expect(moved).not.toBe(first);
    expect(moved.min.x).toBeCloseTo(first.min.x + 10);
  });
});
