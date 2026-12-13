import { TestBed } from '@angular/core/testing';
import { ToolpathControls } from './toolpath-controls';

describe('ToolpathControls', () => {
  function create(): ToolpathControls {
    const fixture = TestBed.createComponent(ToolpathControls);
    fixture.componentRef.setInput('layerCount', 10);
    fixture.componentRef.setInput('layer', 10);
    fixture.componentRef.setInput('layerLabel', 'Layer 10 / 10 · 2.00 mm');
    fixture.componentRef.setInput('coloring', 'TYPE');
    fixture.componentRef.setInput('legend', [{ label: 'Support', color: '#2e9e45' }]);
    fixture.detectChanges();
    return fixture.componentInstance;
  }

  it('reports a valid layer and colouring only', () => {
    const controls = create();
    const layers = vi.fn();
    const colorings = vi.fn();
    controls.layerChange.subscribe(layers);
    controls.coloringChange.subscribe(colorings);

    for (const value of ['4', '0', '11', '2.5', 'x']) {
      controls['changeLayer'](value);
    }
    controls['changeColoring']('FILAMENT');
    controls['changeColoring']('OTHER');

    expect(layers.mock.calls).toEqual([[4]]);
    expect(colorings.mock.calls).toEqual([['FILAMENT']]);
  });
});
