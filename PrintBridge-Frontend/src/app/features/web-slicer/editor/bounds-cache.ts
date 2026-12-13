import { Box3 } from 'three';
import { EditorObject, ObjectShape, ObjectTransform, placedBounds } from './editor-model';

/**
 * Where each object ends up on the bed. Working it out goes over every vertex, so it is only done
 * again for an object whose transform changed (transforms are replaced, never changed in place).
 */
export class BoundsCache {
  private readonly entries = new Map<number, { transform: ObjectTransform; bounds: Box3 }>();

  constructor(private readonly shapes: readonly ObjectShape[]) {}

  boundsOf(object: EditorObject): Box3 {
    const cached = this.entries.get(object.id);
    if (cached && cached.transform === object.transform) {
      return cached.bounds;
    }
    const bounds = placedBounds(this.shapes[object.id], object.transform);
    this.entries.set(object.id, { transform: object.transform, bounds });
    return bounds;
  }
}
