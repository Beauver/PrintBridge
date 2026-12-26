import { PreviewBed, PreviewPlate } from '../../core/models/model-preview.model';
import { EditorScene, SceneObject, SceneSlot } from '../../core/models/web-slicer.model';

const MAGIC = 'PBS1';

interface SceneHeader {
  bed: PreviewBed | null;
  plates: PreviewPlate[];
  slots: SceneSlot[];
  objects: {
    buildItem: number;
    objectId: number;
    name: string | null;
    plate: number;
    placement: number[];
    parts: {
      part: number;
      slot: number;
      painted: boolean;
      paintedSlot: number;
      vertices: number;
      triangles: number;
    }[];
  }[];
}

/**
 * Reads the backend's editor scene (see `SceneEncoder` in the backend): "PBS1", a uint32 header
 * length, a JSON header, then per part of every object float32 positions and uint32 indices, all
 * little-endian. The arrays are views on `buffer`, nothing is copied.
 */
export function decodeScene(buffer: ArrayBuffer): EditorScene {
  if (buffer.byteLength < 8 || new TextDecoder().decode(new Uint8Array(buffer, 0, 4)) !== MAGIC) {
    throw new Error('Not an editor scene');
  }
  const headerLength = new DataView(buffer).getUint32(4, true);
  if (8 + headerLength > buffer.byteLength) {
    throw new Error('The editor scene is incomplete');
  }
  const header = JSON.parse(
    new TextDecoder().decode(new Uint8Array(buffer, 8, headerLength)),
  ) as SceneHeader;
  let offset = 8 + headerLength;
  const objects = header.objects.map((object): SceneObject => {
    const parts = object.parts.map((part) => {
      const positionBytes = part.vertices * 3 * 4;
      const indexBytes = part.triangles * 3 * 4;
      if (offset + positionBytes + indexBytes > buffer.byteLength) {
        throw new Error('The editor scene is incomplete');
      }
      const positions = new Float32Array(buffer, offset, part.vertices * 3);
      offset += positionBytes;
      const indices = new Uint32Array(buffer, offset, part.triangles * 3);
      offset += indexBytes;
      return {
        part: part.part,
        slot: part.slot,
        painted: part.painted,
        paintedSlot: part.paintedSlot,
        positions,
        indices,
      };
    });
    return {
      buildItem: object.buildItem,
      objectId: object.objectId,
      name: object.name,
      plate: object.plate,
      placement: object.placement,
      parts,
    };
  });
  return { bed: header.bed, plates: header.plates, slots: header.slots, objects };
}
