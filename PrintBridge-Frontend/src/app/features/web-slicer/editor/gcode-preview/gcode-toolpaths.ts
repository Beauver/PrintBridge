/** What a toolpath is for, as OrcaSlicer labels its moves (`;TYPE:` / `; FEATURE:`). */
export type MoveType =
  | 'OUTER_WALL'
  | 'INNER_WALL'
  | 'SPARSE_INFILL'
  | 'SOLID_INFILL'
  | 'TOP_BOTTOM'
  | 'SUPPORT'
  | 'SUPPORT_INTERFACE'
  | 'BRIDGE'
  | 'OTHER';

export interface MoveTypeStyle {
  type: MoveType;
  label: string;
  /** "#RRGGBB" */
  color: string;
}

/** The legend, in this order; a segment's `types` entry is an index into it. */
export const MOVE_TYPES: readonly MoveTypeStyle[] = [
  { type: 'OUTER_WALL', label: 'Outer wall', color: '#ff7d38' },
  { type: 'INNER_WALL', label: 'Inner wall', color: '#ffd23f' },
  { type: 'SPARSE_INFILL', label: 'Sparse infill', color: '#b03029' },
  { type: 'SOLID_INFILL', label: 'Solid infill', color: '#9654cc' },
  { type: 'TOP_BOTTOM', label: 'Top / bottom', color: '#e8505b' },
  { type: 'SUPPORT', label: 'Support', color: '#2e9e45' },
  { type: 'SUPPORT_INTERFACE', label: 'Support interface', color: '#86d993' },
  { type: 'BRIDGE', label: 'Bridge', color: '#4d80ba' },
  { type: 'OTHER', label: 'Other', color: '#9aa0a6' },
];

/** OrcaSlicer's names (lower case) per move type; anything else (skirt, brim, prime tower) is OTHER. */
const TYPE_NAMES: ReadonlyMap<string, MoveType> = new Map<string, MoveType>([
  ['outer wall', 'OUTER_WALL'],
  ['overhang wall', 'OUTER_WALL'],
  ['external perimeter', 'OUTER_WALL'],
  ['inner wall', 'INNER_WALL'],
  ['perimeter', 'INNER_WALL'],
  ['sparse infill', 'SPARSE_INFILL'],
  ['internal infill', 'SPARSE_INFILL'],
  ['internal solid infill', 'SOLID_INFILL'],
  ['solid infill', 'SOLID_INFILL'],
  ['gap infill', 'SOLID_INFILL'],
  ['top surface', 'TOP_BOTTOM'],
  ['top solid infill', 'TOP_BOTTOM'],
  ['bottom surface', 'TOP_BOTTOM'],
  ['ironing', 'TOP_BOTTOM'],
  ['support', 'SUPPORT'],
  ['support material', 'SUPPORT'],
  ['support transition', 'SUPPORT'],
  ['support interface', 'SUPPORT_INTERFACE'],
  ['support material interface', 'SUPPORT_INTERFACE'],
  ['bridge', 'BRIDGE'],
  ['bridge infill', 'BRIDGE'],
  ['internal bridge', 'BRIDGE'],
  ['overhang perimeter', 'BRIDGE'],
]);

/** Tools above this are the printer's own codes (Bambu's `T255`, `T1000`), not filament slots. */
const MAX_TOOL = 63;
/** Arcs are drawn as straight pieces of about this length (mm). */
const ARC_PIECE = 1;
const MAX_ARC_PIECES = 72;

export interface ToolpathLayer {
  /** The layer's height (mm). */
  z: number;
  /** The segments up to and including this layer. */
  end: number;
}

/** The extrusion moves of one plate's G-code (#113); travel moves are left out. */
export interface Toolpaths {
  /** Start and end (x, y, z) of each segment: 6 numbers per segment, in bed millimetres. */
  positions: Float32Array;
  /** Per segment, its index in {@link MOVE_TYPES}. */
  types: Uint8Array;
  /** Per segment, the tool (0-based filament slot). */
  tools: Uint8Array;
  layers: ToolpathLayer[];
}

/**
 * Reads OrcaSlicer's G-code: both its own markers (`;LAYER_CHANGE`, `;Z:`, `;TYPE:`) and the
 * Bambu ones it writes for Bambu printers (`; CHANGE_LAYER`, `; Z_HEIGHT:`, `; FEATURE:`).
 * Moves before the first layer (start G-code, purge lines) are left out.
 */
export function parseGcode(text: string): Toolpaths {
  const parser = new GcodeParser();
  let start = 0;
  while (start < text.length) {
    let end = text.indexOf('\n', start);
    if (end < 0) {
      end = text.length;
    }
    parser.line(text.substring(start, end));
    start = end + 1;
  }
  return parser.finish();
}

/** The colour of every segment's two ends (r, g, b from 0 to 1): by move type, or by slot colour. */
export function toolpathColors(
  paths: Toolpaths,
  colorBy: 'TYPE' | 'FILAMENT',
  slotColors: readonly (string | null)[],
  neutral: string,
): Float32Array {
  const typeColors = MOVE_TYPES.map((style) => {
    return rgbOf(style.color);
  });
  const toolColors = slotColors.map((color) => {
    return rgbOf(color ?? neutral);
  });
  const neutralColor = rgbOf(neutral);
  const colors = new Float32Array(paths.types.length * 6);
  for (let segment = 0; segment < paths.types.length; segment++) {
    let color = typeColors[paths.types[segment]];
    if (colorBy === 'FILAMENT') {
      color = toolColors[paths.tools[segment]] ?? neutralColor;
    }
    colors.set(color, segment * 6);
    colors.set(color, segment * 6 + 3);
  }
  return colors;
}

/** The move types the toolpaths use, in legend order. */
export function usedMoveTypes(paths: Toolpaths): MoveTypeStyle[] {
  const used = new Set<number>(paths.types);
  return MOVE_TYPES.filter((_, index) => {
    return used.has(index);
  });
}

/** The tools (0-based slots) the toolpaths use, in order. */
export function usedTools(paths: Toolpaths): number[] {
  return [...new Set<number>(paths.tools)].sort(byNumber);
}

function byNumber(first: number, second: number): number {
  return first - second;
}

/** "#RRGGBB" as r, g, b from 0 to 1. */
function rgbOf(hex: string): number[] {
  const value = parseInt(hex.replace('#', ''), 16);
  return [((value >> 16) & 255) / 255, ((value >> 8) & 255) / 255, (value & 255) / 255];
}

/** A float array that grows as segments come in. */
class GrowingFloats {
  values = new Float32Array(6 * 4096);
  length = 0;

  push(...numbers: number[]): void {
    if (this.length + numbers.length > this.values.length) {
      const bigger = new Float32Array(this.values.length * 2);
      bigger.set(this.values);
      this.values = bigger;
    }
    this.values.set(numbers, this.length);
    this.length += numbers.length;
  }
}

class GrowingBytes {
  values = new Uint8Array(4096);
  length = 0;

  push(value: number): void {
    if (this.length === this.values.length) {
      const bigger = new Uint8Array(this.values.length * 2);
      bigger.set(this.values);
      this.values = bigger;
    }
    this.values[this.length] = value;
    this.length++;
  }
}

class GcodeParser {
  private readonly positions = new GrowingFloats();
  private readonly types = new GrowingBytes();
  private readonly tools = new GrowingBytes();
  private readonly layers: ToolpathLayer[] = [];
  private x = 0;
  private y = 0;
  private z = 0;
  private e = 0;
  private absolutePositions = true;
  private relativeExtrusion = false;
  private type = MOVE_TYPES.length - 1;
  private tool = 0;
  /** The layer being read, from the first layer change on. */
  private layer: { z: number } | null = null;

  line(raw: string): void {
    const line = raw.trim();
    if (line.startsWith(';')) {
      this.comment(line.substring(1).trim());
      return;
    }
    const code = line.split(';')[0].trim();
    if (code === '') {
      return;
    }
    const words = code.split(/\s+/);
    const command = words[0].toUpperCase();
    const params = paramsOf(words);
    if (command === 'G0' || command === 'G1') {
      this.move(params, false, false);
    } else if (command === 'G2' || command === 'G3') {
      this.move(params, true, command === 'G2');
    } else if (command === 'G90') {
      this.absolutePositions = true;
    } else if (command === 'G91') {
      this.absolutePositions = false;
    } else if (command === 'M82') {
      this.relativeExtrusion = false;
    } else if (command === 'M83') {
      this.relativeExtrusion = true;
    } else if (command === 'G92') {
      this.setPosition(params);
    } else if (/^T\d+$/.test(command)) {
      const tool = Number(command.substring(1));
      if (tool <= MAX_TOOL) {
        this.tool = tool;
      }
    }
  }

  finish(): Toolpaths {
    this.closeLayer();
    return {
      positions: this.positions.values.slice(0, this.positions.length),
      types: this.types.values.slice(0, this.types.length),
      tools: this.tools.values.slice(0, this.tools.length),
      layers: this.layers,
    };
  }

  private comment(text: string): void {
    const upper = text.toUpperCase();
    if (upper === 'LAYER_CHANGE' || upper === 'CHANGE_LAYER') {
      this.closeLayer();
      this.layer = { z: this.z };
      return;
    }
    const colon = text.indexOf(':');
    if (colon < 0) {
      return;
    }
    const key = text.substring(0, colon).trim().toUpperCase();
    const value = text.substring(colon + 1).trim();
    if ((key === 'Z' || key === 'Z_HEIGHT') && this.layer) {
      const z = Number(value);
      if (Number.isFinite(z)) {
        this.layer.z = z;
      }
    } else if (key === 'TYPE' || key === 'FEATURE') {
      this.type = typeIndexOf(value);
    }
  }

  private closeLayer(): void {
    if (this.layer) {
      this.layers.push({ z: this.layer.z, end: this.types.length });
    }
  }

  private setPosition(params: Map<string, number>): void {
    this.x = params.get('X') ?? this.x;
    this.y = params.get('Y') ?? this.y;
    this.z = params.get('Z') ?? this.z;
    this.e = params.get('E') ?? this.e;
  }

  private move(params: Map<string, number>, arc: boolean, clockwise: boolean): void {
    const fromX = this.x;
    const fromY = this.y;
    const fromZ = this.z;
    const toX = this.target(fromX, params.get('X'));
    const toY = this.target(fromY, params.get('Y'));
    const toZ = this.target(fromZ, params.get('Z'));
    const extruded = this.extruded(params.get('E'));
    this.x = toX;
    this.y = toY;
    this.z = toZ;
    if (!this.layer || extruded <= 0) {
      return;
    }
    if (!arc) {
      this.addSegment(fromX, fromY, fromZ, toX, toY, toZ);
      return;
    }
    const centerX = fromX + (params.get('I') ?? 0);
    const centerY = fromY + (params.get('J') ?? 0);
    const points = arcPoints(fromX, fromY, toX, toY, centerX, centerY, clockwise);
    let previous = { x: fromX, y: fromY, z: fromZ };
    points.forEach((point, index) => {
      const z = fromZ + ((toZ - fromZ) * (index + 1)) / points.length;
      this.addSegment(previous.x, previous.y, previous.z, point.x, point.y, z);
      previous = { x: point.x, y: point.y, z };
    });
  }

  private target(current: number, value: number | undefined): number {
    if (value === undefined) {
      return current;
    }
    if (this.absolutePositions) {
      return value;
    }
    return current + value;
  }

  /** How much filament the move pushes; 0 without E, negative for a retraction. */
  private extruded(value: number | undefined): number {
    if (value === undefined) {
      return 0;
    }
    if (this.relativeExtrusion) {
      return value;
    }
    const amount = value - this.e;
    this.e = value;
    return amount;
  }

  private addSegment(
    fromX: number,
    fromY: number,
    fromZ: number,
    toX: number,
    toY: number,
    toZ: number,
  ): void {
    if (fromX === toX && fromY === toY && fromZ === toZ) {
      return;
    }
    this.positions.push(fromX, fromY, fromZ, toX, toY, toZ);
    this.types.push(this.type);
    this.tools.push(this.tool);
  }
}

function paramsOf(words: string[]): Map<string, number> {
  const params = new Map<string, number>();
  for (const word of words.slice(1)) {
    const value = Number(word.substring(1));
    if (word.length > 1 && Number.isFinite(value)) {
      params.set(word[0].toUpperCase(), value);
    }
  }
  return params;
}

function typeIndexOf(name: string): number {
  const type = TYPE_NAMES.get(name.toLowerCase()) ?? 'OTHER';
  return MOVE_TYPES.findIndex((style) => {
    return style.type === type;
  });
}

/** The points of an arc (G2 clockwise, G3 counter-clockwise) after its start, ending at its end. */
function arcPoints(
  fromX: number,
  fromY: number,
  toX: number,
  toY: number,
  centerX: number,
  centerY: number,
  clockwise: boolean,
): { x: number; y: number }[] {
  const radius = Math.hypot(fromX - centerX, fromY - centerY);
  const startAngle = Math.atan2(fromY - centerY, fromX - centerX);
  const endAngle = Math.atan2(toY - centerY, toX - centerX);
  let sweep = endAngle - startAngle;
  if (clockwise && sweep >= 0) {
    sweep -= 2 * Math.PI;
  } else if (!clockwise && sweep <= 0) {
    sweep += 2 * Math.PI;
  }
  const pieces = Math.min(
    MAX_ARC_PIECES,
    Math.max(1, Math.ceil((Math.abs(sweep) * radius) / ARC_PIECE)),
  );
  const points: { x: number; y: number }[] = [];
  for (let piece = 1; piece < pieces; piece++) {
    const angle = startAngle + (sweep * piece) / pieces;
    points.push({ x: centerX + radius * Math.cos(angle), y: centerY + radius * Math.sin(angle) });
  }
  points.push({ x: toX, y: toY });
  return points;
}
