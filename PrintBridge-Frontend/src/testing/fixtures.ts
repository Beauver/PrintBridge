/** Test fixtures shared by the specs; not part of the app build (see tsconfig.app.json). */
import { AuthResponse, User } from '../app/core/models/account.model';
import { ModelInfo, SlicingInfo } from '../app/core/models/model-info.model';
import { PreviewMesh } from '../app/core/models/model-preview.model';
import {
  PrintRequest,
  PrintRequestSummary,
  RequestLink,
  UploadedFile,
} from '../app/core/models/print-request.model';
import { Printer, Settings } from '../app/core/models/settings.model';
import { SlicerPrinter, SlicerProfiles } from '../app/core/models/slicer.model';
import { FilamentChoice, SpoolmanFilament } from '../app/core/models/spoolman.model';
import {
  EditorScene,
  EditorSlice,
  EditorSliceOptions,
  ScenePart,
  SlicerDraft,
} from '../app/core/models/web-slicer.model';

export const ADMIN: User = {
  id: 1,
  username: 'admin',
  email: 'admin@example.com',
  role: 'ADMIN',
  createdAt: '2026-01-01T00:00:00Z',
};
export const ALICE: User = {
  id: 2,
  username: 'alice',
  email: 'alice@example.com',
  role: 'USER',
  createdAt: '2026-01-02T00:00:00Z',
};

export function authResponse(user: User, token = 'access-token'): AuthResponse {
  return { accessToken: token, expiresIn: 900, user };
}

export const UPLOADED_FILE: UploadedFile = {
  id: 7,
  kind: 'FILE',
  originalFilename: 'benchy.stl',
  type: 'STL',
  sizeBytes: 2048,
  url: null,
  linkName: null,
  quantity: 1,
  status: 'PENDING',
  declineReason: null,
  nextStatuses: ['ACCEPTED', 'DECLINED'],
  createdAt: '2026-02-01T10:00:00Z',
  filamentChoices: [],
  unmatchedColors: [],
  modelInfo: {
    status: 'PENDING',
    plates: [],
    slicing: { status: null },
  } as unknown as ModelInfo,
};

/** A link (#59) without a name. */
export const LINK: RequestLink = {
  id: 9,
  kind: 'LINK',
  originalFilename: null,
  type: null,
  sizeBytes: null,
  url: 'https://www.printables.com/model/1',
  linkName: null,
  quantity: 2,
  status: 'PENDING',
  declineReason: null,
  nextStatuses: ['ACCEPTED', 'DECLINED'],
  createdAt: '2026-02-01T10:00:00Z',
  modelInfo: null,
  filamentChoices: [],
  unmatchedColors: [],
};

export const REQUEST: PrintRequest = {
  id: 4,
  name: 'Benchy',
  description: 'Red please',
  status: 'SUBMITTED',
  finalPrice: null,
  declineReason: null,
  cancelReason: null,
  paidAt: null,
  ownerId: 2,
  ownerUsername: 'alice',
  createdAt: '2026-02-01T10:00:00Z',
  updatedAt: '2026-02-01T10:00:00Z',
  files: [UPLOADED_FILE],
  totals: {
    files: 1,
    links: 0,
    declined: 0,
    completed: 0,
    copies: 1,
    grams: null,
    weight: null,
    printSeconds: null,
    printTimePartial: false,
    fits: null,
  },
  nextStatuses: ['IN_REVIEW', 'ACCEPTED', 'DECLINED'],
  filamentSelection: false,
  notEnoughFilamentMessage: 'Order it',
  noMatchMessage: 'Pick another',
  estimatedPrice: null,
  currency: 'EUR',
};

export const REQUEST_SUMMARY: PrintRequestSummary = {
  id: 4,
  name: 'Benchy',
  status: 'SUBMITTED',
  finalPrice: null,
  paidAt: null,
  ownerUsername: 'alice',
  createdAt: '2026-02-01T10:00:00Z',
  itemsCompleted: 0,
  itemsActive: 1,
  estimatedPrice: null,
  currency: 'EUR',
};

/** Server slicing switched off, file never queued. */
export const NO_SLICING: SlicingInfo = {
  enabled: false,
  status: null,
  printer: null,
  nozzle: null,
  madeForPrinter: null,
  madeForNozzle: null,
  custom: false,
  process: null,
  filament: null,
  error: null,
};

/** An analysed STL: one plate of 20 × 10 × 5 mm with an estimated weight. */
export const STL_INFO: ModelInfo = {
  status: 'ANALYZED',
  source: 'MESH',
  volumeCm3: 1,
  totalGrams: 4,
  weight: 'ESTIMATED',
  printSeconds: null,
  fits: null,
  fitPrinter: null,
  plates: [
    {
      index: 1,
      name: null,
      width: 20,
      depth: 10,
      height: 5,
      grams: 4,
      estimated: true,
      printSeconds: null,
      fits: null,
      filaments: [],
      sliceError: null,
      gcodeSaved: false,
    },
  ],
  slicing: NO_SLICING,
};

/** No printers, slicing off. */
export const NO_SETTINGS: Settings = {
  slicing: { enabled: false, timeoutMinutes: 10, webSlicer: 'OFF', saveGcode: false },
  defaultPrinterId: null,
  printers: [],
  uploads: { maxFiles: 10, maxFileSizeMb: 100, ceilingMb: 100 },
  spoolman: {
    enabled: false,
    colorSelection: false,
    prices: false,
    autoMatch: false,
    matchTolerance: 20,
    notEnoughMessage: 'Order it',
    noMatchMessage: 'Pick another',
  },
  pricing: { currency: 'EUR', markup: 1, pricePer100Grams: 0 },
};

/** The P1S as the slicer lists it (0.2, 0.4 and 0.6 mm nozzles). */
export const SLICER_P1S: SlicerPrinter = {
  model: 'Bambu Lab P1S',
  vendor: 'BBL',
  nozzles: [0.2, 0.4, 0.6].map((diameter) => {
    return { diameter, machine: `P1S ${diameter}`, bed: { x: 256, y: 256, z: 250 } };
  }),
};

/** A saved P1S, ready for slicing. */
export const SAVED_P1S: Printer = {
  id: 1,
  model: 'Bambu Lab P1S',
  buildPlate: { x: 256, y: 256, z: 250 },
  ownedNozzles: [0.2, 0.4],
  defaultNozzle: 0.4,
  process: '0.20mm Standard',
  filament: 'PLA Basic',
};

/** Two plates: plate 1 "Lid" with one red triangle, plate 2 empty; on a 256 × 256 × 250 bed. */
export const TRIANGLE_MESH: PreviewMesh = {
  bed: { x: 256, y: 256, z: 250 },
  plates: [
    { index: 1, name: 'Lid' },
    { index: 2, name: null },
  ],
  parts: [
    {
      plate: 1,
      color: '#FF0000',
      positions: new Float32Array([0, 0, 0, 10, 0, 0, 0, 10, 5]),
      indices: new Uint32Array([0, 1, 2]),
    },
  ],
};

/** Writes a mesh the way the backend's `MeshEncoder` does (without the gzip). */
export function encodeMesh(mesh: PreviewMesh): ArrayBuffer {
  const header = {
    bed: mesh.bed,
    plates: mesh.plates,
    parts: mesh.parts.map((part) => {
      return {
        plate: part.plate,
        color: part.color,
        vertices: part.positions.length / 3,
        triangles: part.indices.length / 3,
      };
    }),
  };
  let json = JSON.stringify(header);
  while (new TextEncoder().encode(json).length % 4 !== 0) {
    json += ' ';
  }
  const headerBytes = new TextEncoder().encode(json);
  const bodyLength = mesh.parts.reduce((total, part) => {
    return total + part.positions.byteLength + part.indices.byteLength;
  }, 0);
  const buffer = new ArrayBuffer(8 + headerBytes.length + bodyLength);
  const bytes = new Uint8Array(buffer);
  bytes.set(new TextEncoder().encode('PBM1'), 0);
  new DataView(buffer).setUint32(4, headerBytes.length, true);
  bytes.set(headerBytes, 8);
  let offset = 8 + headerBytes.length;
  for (const part of mesh.parts) {
    bytes.set(
      new Uint8Array(part.positions.buffer, part.positions.byteOffset, part.positions.byteLength),
      offset,
    );
    offset += part.positions.byteLength;
    bytes.set(
      new Uint8Array(part.indices.buffer, part.indices.byteOffset, part.indices.byteLength),
      offset,
    );
    offset += part.indices.byteLength;
  }
  return buffer;
}

/** A red PLA in Spoolman with 412 g left (#11). */
export const SPOOLMAN_RED: SpoolmanFilament = {
  id: 3,
  name: 'PLA Basic Red',
  vendor: 'Acme',
  material: 'PLA',
  color: '#FF0000',
  colors: [],
  gramsLeft: 412,
};

/** Red PLA chosen for the white PLA on plate 1, with enough left. */
export const RED_FOR_WHITE: FilamentChoice = {
  id: 12,
  wholeItem: false,
  plateIndex: 1,
  originalType: 'PLA',
  originalColor: '#FFFFFF',
  spoolmanFilamentId: 3,
  name: 'PLA Basic Red',
  vendor: 'Acme',
  material: 'PLA',
  color: '#FF0000',
  colors: [],
  chosenAt: '2026-02-01T10:00:00Z',
  orphaned: false,
  inSpoolman: true,
  gramsLeft: 412,
  gramsNeeded: 33.69,
  notEnough: false,
  source: 'MANUAL',
};

/** A cube from 0, 0, 0 to `size` on every axis: 8 corners, 12 triangles. */
export function cubePart(size: number, slot = 1, part = 1): ScenePart {
  const positions: number[] = [];
  for (const z of [0, size]) {
    for (const y of [0, size]) {
      for (const x of [0, size]) {
        positions.push(x, y, z);
      }
    }
  }
  const indices = [
    0, 2, 1, 1, 2, 3, 4, 5, 6, 5, 7, 6, 0, 1, 4, 1, 5, 4, 2, 6, 3, 3, 6, 7, 0, 4, 2, 2, 4, 6, 1, 3,
    5, 3, 7, 5,
  ];
  return {
    part,
    slot,
    painted: false,
    paintedSlot: 0,
    positions: new Float32Array(positions),
    indices: new Uint32Array(indices),
  };
}

/** A cube like {@link cubePart} that is its part's colour painting with `paintedSlot` (#121). */
export function paintedCubePart(
  size: number,
  slot: number,
  paintedSlot: number,
  part = 1,
): ScenePart {
  return { ...cubePart(size, slot, part), painted: true, paintedSlot };
}

/** A 3MF placement that only moves: x, y, z. */
export function movedBy(x: number, y: number, z: number): number[] {
  return [1, 0, 0, 0, 1, 0, 0, 0, 1, x, y, z];
}

/**
 * Plate 1 "Lid" with a 10 mm cube "Body" at 100, 100 in slot 1 (red PLA) and an unnamed 20 mm cube
 * at 150, 100 in slot 2 (unknown); plate 2 empty; on a 256 × 256 × 250 bed.
 */
export const CUBE_SCENE: EditorScene = {
  bed: { x: 256, y: 256, z: 250 },
  plates: [
    { index: 1, name: 'Lid' },
    { index: 2, name: null },
  ],
  slots: [
    { type: 'PLA', color: '#FF0000' },
    { type: null, color: null },
  ],
  objects: [
    {
      buildItem: 0,
      objectId: 1,
      name: 'Body',
      plate: 1,
      placement: movedBy(100, 100, 0),
      parts: [cubePart(10)],
    },
    {
      buildItem: 1,
      objectId: 2,
      name: null,
      plate: 1,
      placement: movedBy(150, 100, 0),
      parts: [cubePart(20, 2)],
    },
  ],
};

/** Writes a scene the way the backend's `SceneEncoder` does (without the gzip). */
export function encodeScene(scene: EditorScene): ArrayBuffer {
  const header = {
    bed: scene.bed,
    plates: scene.plates,
    slots: scene.slots,
    objects: scene.objects.map((object) => {
      return {
        buildItem: object.buildItem,
        objectId: object.objectId,
        name: object.name,
        plate: object.plate,
        placement: object.placement,
        parts: object.parts.map((part) => {
          return {
            part: part.part,
            slot: part.slot,
            painted: part.painted,
            paintedSlot: part.paintedSlot,
            vertices: part.positions.length / 3,
            triangles: part.indices.length / 3,
          };
        }),
      };
    }),
  };
  let json = JSON.stringify(header);
  while (new TextEncoder().encode(json).length % 4 !== 0) {
    json += ' ';
  }
  const headerBytes = new TextEncoder().encode(json);
  const parts = scene.objects.flatMap((object) => {
    return object.parts;
  });
  const bodyLength = parts.reduce((total, part) => {
    return total + part.positions.byteLength + part.indices.byteLength;
  }, 0);
  const buffer = new ArrayBuffer(8 + headerBytes.length + bodyLength);
  const bytes = new Uint8Array(buffer);
  bytes.set(new TextEncoder().encode('PBS1'), 0);
  new DataView(buffer).setUint32(4, headerBytes.length, true);
  bytes.set(headerBytes, 8);
  let offset = 8 + headerBytes.length;
  for (const part of parts) {
    bytes.set(
      new Uint8Array(part.positions.buffer, part.positions.byteOffset, part.positions.byteLength),
      offset,
    );
    offset += part.positions.byteLength;
    bytes.set(
      new Uint8Array(part.indices.buffer, part.indices.byteOffset, part.indices.byteLength),
      offset,
    );
    offset += part.indices.byteLength;
  }
  return buffer;
}

/** A draft of the Slicer page. */
export const CUBE_DRAFT: SlicerDraft = {
  id: 5,
  filename: 'cube.3mf',
  sizeBytes: 2048,
  createdAt: '2026-12-13T10:00:00Z',
  expiresAt: '2026-12-14T10:00:00Z',
};

/** Slice settings of a plain model: two printers, the second with a smaller bed. */
export const EDITOR_SLICE_OPTIONS: EditorSliceOptions = {
  printers: [
    {
      id: 1,
      model: 'Bambu Lab P1S',
      ownedNozzles: [0.4, 0.6],
      defaultNozzle: 0.4,
      process: '0.20mm Standard @BBL X1C',
      filament: 'Bambu PLA Basic @BBL X1C',
      bed: { x: 256, y: 256, z: 250 },
    },
    {
      id: 2,
      model: 'Bambu Lab A1 mini',
      ownedNozzles: [0.4],
      defaultNozzle: 0.4,
      process: null,
      filament: null,
      bed: { x: 180, y: 180, z: 180 },
    },
  ],
  project: false,
  projectPrinter: null,
  projectNozzle: null,
  start: {
    printerId: 1,
    nozzle: 0.4,
    projectSettings: false,
    process: '0.20mm Standard @BBL X1C',
    projectFilaments: false,
    filament: 'Bambu PLA Basic @BBL X1C',
  },
  projectOverrides: null,
  projectSlots: 0,
  filamentSelection: false,
};

/** A finished editor slice: plate 1 sliced, plate 2 refused. */
export const EDITOR_SLICE: EditorSlice = {
  id: 'b7d2c1f0-0000-4000-8000-000000000001',
  status: 'DONE',
  error: null,
  printer: 'Bambu Lab P1S',
  nozzle: 0.4,
  plates: [
    {
      index: 1,
      name: 'Lid',
      grams: 12.5,
      printSeconds: 3600,
      filaments: [{ slot: 1, type: 'PLA', color: '#FF0000', grams: 12.5 }],
      error: null,
    },
    {
      index: 2,
      name: null,
      grams: null,
      printSeconds: null,
      filaments: [],
      error: 'Nothing to print on this plate',
    },
  ],
  grams: 12.5,
  printSeconds: 3600,
  price: { amount: 1.25, partial: false },
  currency: 'EUR',
};

/** The profiles of the P1S with a 0.4 mm nozzle. */
export const SLICER_PROFILES: SlicerProfiles = {
  machine: 'Bambu Lab P1S 0.4 nozzle',
  processes: ['0.20mm Standard @BBL X1C', '0.16mm Optimal @BBL X1C'],
  filaments: ['Bambu PLA Basic @BBL X1C', 'Generic PETG @BBL X1C'],
};
