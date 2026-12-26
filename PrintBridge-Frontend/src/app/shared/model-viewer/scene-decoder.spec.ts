import { CUBE_SCENE, cubePart, encodeScene, paintedCubePart } from '../../../testing/fixtures';
import { decodeScene } from './scene-decoder';

describe('decodeScene', () => {
  it('reads whether a mesh is painted and with which slot', () => {
    const painted = {
      ...CUBE_SCENE,
      objects: [{ ...CUBE_SCENE.objects[0], parts: [cubePart(10, 2), paintedCubePart(10, 2, 3)] }],
    };

    const parts = decodeScene(encodeScene(painted)).objects[0].parts;

    expect(
      parts.map((part) => {
        return [part.slot, part.painted, part.paintedSlot];
      }),
    ).toEqual([
      [2, false, 0],
      [2, true, 3],
    ]);
  });

  it('reads the header and the arrays of every part', () => {
    const scene = decodeScene(encodeScene(CUBE_SCENE));

    expect(scene.bed).toEqual(CUBE_SCENE.bed);
    expect(scene.plates).toEqual(CUBE_SCENE.plates);
    expect(scene.objects).toHaveLength(2);
    expect(scene.objects[0].name).toBe('Body');
    expect(scene.objects[0].placement).toEqual(CUBE_SCENE.objects[0].placement);
    expect(Array.from(scene.objects[1].parts[0].positions)).toEqual(
      Array.from(CUBE_SCENE.objects[1].parts[0].positions),
    );
    expect(Array.from(scene.objects[1].parts[0].indices)).toEqual(
      Array.from(CUBE_SCENE.objects[1].parts[0].indices),
    );
  });

  it('refuses what is not a complete scene', () => {
    expect(() => {
      return decodeScene(new ArrayBuffer(4));
    }).toThrow('Not an editor scene');
    const encoded = encodeScene(CUBE_SCENE);
    expect(() => {
      return decodeScene(encoded.slice(0, encoded.byteLength - 4));
    }).toThrow('The editor scene is incomplete');
    const header = new ArrayBuffer(8);
    new Uint8Array(header).set(new TextEncoder().encode('PBS1'));
    new DataView(header).setUint32(4, 100, true);
    expect(() => {
      return decodeScene(header);
    }).toThrow('The editor scene is incomplete');
  });
});
