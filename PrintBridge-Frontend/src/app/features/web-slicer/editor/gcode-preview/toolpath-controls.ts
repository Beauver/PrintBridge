import { Component, input, output } from '@angular/core';

/** How the G-code preview colours the toolpaths (#113). */
export type ToolpathColoring = 'TYPE' | 'FILAMENT';

/** One colour of the legend. */
export interface LegendEntry {
  label: string;
  /** "#RRGGBB" */
  color: string;
}

/**
 * Under the editor's 3D view while it previews the G-code (#113): which layers are shown, how the
 * toolpaths are coloured and what the colours mean. The page keeps the state.
 */
@Component({
  selector: 'app-toolpath-controls',
  templateUrl: './toolpath-controls.html',
  styleUrl: './toolpath-controls.css',
})
export class ToolpathControls {
  readonly layerCount = input.required<number>();
  /** Shown are the layers 1 to this one. */
  readonly layer = input.required<number>();
  /** "Layer 42 / 180 · 8.40 mm" */
  readonly layerLabel = input.required<string>();
  readonly coloring = input.required<ToolpathColoring>();
  readonly legend = input.required<LegendEntry[]>();
  readonly layerChange = output<number>();
  readonly coloringChange = output<ToolpathColoring>();

  protected changeLayer(value: string): void {
    const layer = Number(value);
    if (Number.isInteger(layer) && layer >= 1 && layer <= this.layerCount()) {
      this.layerChange.emit(layer);
    }
  }

  protected changeColoring(value: string): void {
    if (value === 'TYPE' || value === 'FILAMENT') {
      this.coloringChange.emit(value);
    }
  }
}
