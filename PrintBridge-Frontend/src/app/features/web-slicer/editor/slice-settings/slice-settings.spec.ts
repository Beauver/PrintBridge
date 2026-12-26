import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { EDITOR_SLICE_OPTIONS, SLICER_PROFILES } from '../../../../../testing/fixtures';
import { EditorSliceOptions, EditorSliceSettings } from '../../../../core/models/web-slicer.model';
import { WebSlicerService } from '../../web-slicer.service';
import {
  DEFAULT_OVERRIDES,
  pick,
  PROJECT_FILAMENTS,
  PROJECT_OWN,
  SliceSettings,
  wholeNumber,
} from './slice-settings';

const PROJECT_OPTIONS: EditorSliceOptions = {
  ...EDITOR_SLICE_OPTIONS,
  project: true,
  projectPrinter: 'Bambu Lab P1S',
  projectNozzle: 0.4,
  projectSlots: 1,
  start: {
    printerId: 1,
    nozzle: 0.4,
    projectSettings: true,
    process: null,
    projectFilaments: true,
    filament: null,
  },
  projectOverrides: { infill: 25, wallLoops: 4, supports: true },
};

function httpError(status: number, message: string): () => HttpErrorResponse {
  return () => {
    return new HttpErrorResponse({ status, error: { message } });
  };
}

describe('SliceSettings', () => {
  const slicer = { getSliceOptions: vi.fn(), getProfiles: vi.fn(), getProcessOverrides: vi.fn() };
  let beds: unknown[];
  let changes: number;
  let requested: EditorSliceSettings[];

  function create(): ComponentFixture<SliceSettings> {
    const fixture = TestBed.createComponent(SliceSettings);
    fixture.componentRef.setInput('source', { kind: 'draft', draftId: 5 });
    fixture.componentInstance.bedChanged.subscribe((bed) => {
      beds.push(bed);
    });
    fixture.componentInstance.changed.subscribe(() => {
      changes++;
    });
    fixture.componentInstance.sliceRequested.subscribe((settings) => {
      requested.push(settings);
    });
    fixture.detectChanges();
    return fixture;
  }

  beforeEach(() => {
    vi.clearAllMocks();
    beds = [];
    changes = 0;
    requested = [];
    slicer.getSliceOptions.mockReturnValue(of(EDITOR_SLICE_OPTIONS));
    slicer.getProfiles.mockReturnValue(of(SLICER_PROFILES));
    slicer.getProcessOverrides.mockReturnValue(of({ infill: 15, wallLoops: 3, supports: false }));
    TestBed.configureTestingModule({
      providers: [{ provide: WebSlicerService, useValue: slicer }],
    });
  });

  it("starts from the printer's own profiles and the process's overrides", () => {
    const settings = create().componentInstance;

    expect(slicer.getSliceOptions).toHaveBeenCalledWith({ kind: 'draft', draftId: 5 });
    expect(slicer.getProfiles).toHaveBeenCalledWith(1, 0.4);
    expect(slicer.getProcessOverrides).toHaveBeenCalledWith('0.20mm Standard @BBL X1C');
    expect(beds).toEqual([{ x: 256, y: 256, z: 250 }]);
    expect(settings['wallLoops']()).toBe(3);
    expect(settings['canSlice']()).toBe(true);
    expect(changes).toBe(0);

    settings['slice']();

    expect(requested).toEqual([
      {
        printerId: 1,
        nozzle: 0.4,
        projectSettings: false,
        process: '0.20mm Standard @BBL X1C',
        projectFilaments: false,
        filament: 'Bambu PLA Basic @BBL X1C',
        overrides: { infill: 15, wallLoops: 3, supports: false },
      },
    ]);
  });

  it("starts a project from its own settings and the designer's values", () => {
    slicer.getSliceOptions.mockReturnValue(of(PROJECT_OPTIONS));
    const settings = create().componentInstance;

    expect(settings['process']()).toBe(PROJECT_OWN);
    expect(settings['filament']()).toBe(PROJECT_FILAMENTS);
    expect(settings['infill']()).toBe(25);
    expect(settings['supports']()).toBe(true);
    expect(slicer.getProcessOverrides).not.toHaveBeenCalled();

    settings['slice']();
    expect(requested[0].projectSettings).toBe(true);
    expect(requested[0].process).toBeNull();
    expect(requested[0].projectFilaments).toBe(true);
    expect(requested[0].filament).toBeNull();
  });

  it("falls back from the project's own settings on another printer", () => {
    slicer.getSliceOptions.mockReturnValue(of(PROJECT_OPTIONS));
    const settings = create().componentInstance;

    settings['onPrinterChange']('2');

    expect(beds).toEqual([
      { x: 256, y: 256, z: 250 },
      { x: 180, y: 180, z: 180 },
    ]);
    expect(changes).toBe(1);
    expect(slicer.getProfiles).toHaveBeenLastCalledWith(2, 0.4);
    expect(settings['ownSettingsPossible']()).toBe(false);
    expect(settings['process']()).toBe(SLICER_PROFILES.processes[0]);
    expect(settings['filament']()).toBe(PROJECT_FILAMENTS);
    expect(settings['infill']()).toBe(25);
  });

  it("offers the project's filaments only with the project's number of slots", () => {
    slicer.getSliceOptions.mockReturnValue(of(PROJECT_OPTIONS));
    const fixture = create();
    const settings = fixture.componentInstance;
    expect(settings['filamentValid']()).toBe(true);

    fixture.componentRef.setInput('slotCount', 2);

    expect(settings['projectFilamentsPossible']()).toBe(false);
    expect(settings['canSlice']()).toBe(false);
    expect(settings['filamentError']()).toBe(
      "The project's filaments need its 1 filament slots; choose a filament profile",
    );
  });

  it('tells whether slots are picked from Spoolman', () => {
    slicer.getSliceOptions.mockReturnValue(
      of({ ...EDITOR_SLICE_OPTIONS, filamentSelection: true }),
    );
    const selections: boolean[] = [];
    const fixture = TestBed.createComponent(SliceSettings);
    fixture.componentRef.setInput('source', { kind: 'draft', draftId: 5 });
    fixture.componentInstance.filamentSelectionChanged.subscribe((enabled) => {
      selections.push(enabled);
    });
    fixture.detectChanges();

    expect(selections).toEqual([true]);
  });

  it("takes the new printer's nozzle when it lacks the chosen one", () => {
    const settings = create().componentInstance;
    settings['onNozzleChange']('0.6');
    expect(slicer.getProfiles).toHaveBeenLastCalledWith(1, 0.6);

    settings['onPrinterChange']('2');
    expect(settings['nozzle']()).toBe(0.4);

    settings['onPrinterChange']('99');
    expect(settings['printer']()).toBeNull();
  });

  it('uses the defaults where a profile leaves a setting open', () => {
    slicer.getProcessOverrides.mockReturnValue(
      of({ infill: null, wallLoops: null, supports: null }),
    );
    const settings = create().componentInstance;
    expect(settings['infill']()).toBe(DEFAULT_OVERRIDES.infill);

    slicer.getProcessOverrides.mockReturnValue(throwError(httpError(503, 'down')));
    settings['onProcessChange']('0.16mm Optimal @BBL X1C');
    expect(settings['wallLoops']()).toBe(DEFAULT_OVERRIDES.wallLoops);
    expect(changes).toBe(1);
  });

  it('only slices with valid settings', () => {
    const settings = create().componentInstance;

    settings['onFilamentInput']('Bambu');
    expect(settings['filamentError']()).toBe('Choose a filament profile from the list');
    expect(settings['canSlice']()).toBe(false);
    settings['onFilamentInput']('Generic PETG @BBL X1C');
    expect(settings['filamentError']()).toBeNull();

    settings['onInfillInput']('150');
    expect(settings['overridesValid']()).toBe(false);
    settings['slice']();
    expect(requested).toEqual([]);
    settings['onInfillInput']('abc');
    expect(settings['infill']()).toBeNull();
    settings['onInfillInput']('40');
    settings['onWallLoopsInput']('5');
    settings['toggleSupports']();
    expect(settings['canSlice']()).toBe(true);

    settings['slice']();
    expect(requested[0].overrides).toEqual({ infill: 40, wallLoops: 5, supports: true });
    expect(requested[0].filament).toBe('Generic PETG @BBL X1C');
    expect(changes).toBe(7);
  });

  it("can't slice while busy or without profiles", () => {
    const fixture = create();
    fixture.componentRef.setInput('busy', true);
    expect(fixture.componentInstance['canSlice']()).toBe(false);

    slicer.getProfiles.mockReturnValue(throwError(httpError(503, 'Slicer is down')));
    fixture.componentRef.setInput('busy', false);
    fixture.componentInstance['onNozzleChange']('0.6');
    expect(fixture.componentInstance['profilesError']()).toBe('Slicer is down');
    expect(fixture.componentInstance['canSlice']()).toBe(false);
  });

  it('says when there is nothing to slice on', () => {
    slicer.getSliceOptions.mockReturnValue(of({ ...EDITOR_SLICE_OPTIONS, printers: [] }));
    expect(create().componentInstance['loadError']()).toBe(
      'Add a printer with nozzles and profiles in Settings first.',
    );

    slicer.getSliceOptions.mockReturnValue(throwError(httpError(403, 'Not for you')));
    expect(create().componentInstance['loadError']()).toBe('Not for you');
  });

  it('picks profiles that still fit', () => {
    expect(pick('a', ['a', 'b'], false, null, '')).toBe('a');
    expect(pick('', ['a'], true, null, '')).toBe('');
    expect(pick('x', ['a', 'b'], true, 'b', '')).toBe('');
    expect(pick('x', ['a', 'b'], false, 'b', '')).toBe('b');
    expect(pick('x', ['a', 'b'], false, 'c', '')).toBe('a');
    expect(pick('x', [], false, null, '')).toBe('');
  });

  it('reads whole numbers only', () => {
    expect(wholeNumber(' 12 ')).toBe(12);
    expect(wholeNumber('1.5')).toBeNull();
    expect(wholeNumber('')).toBeNull();
  });
});
