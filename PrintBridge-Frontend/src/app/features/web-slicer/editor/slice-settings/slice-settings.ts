import {
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { errorMessage } from '../../../../core/http/api-error';
import { PreviewBed } from '../../../../core/models/model-preview.model';
import { SlicerProfiles } from '../../../../core/models/slicer.model';
import {
  EditorPrinter,
  EditorSliceOptions,
  EditorSliceSettings,
  EditorSource,
  SliceOverrides,
} from '../../../../core/models/web-slicer.model';
import { formatNozzle } from '../../../../shared/format/model-info-display';
import { WebSlicerService } from '../../web-slicer.service';

/** The process select's value for "Project's own settings". */
export const PROJECT_OWN = '';

/** What the filament field holds for the project's filaments; offered as a suggestion. */
export const PROJECT_FILAMENTS = "Project's filaments";

/**
 * What the overrides start from where a profile leaves a setting to OrcaSlicer's default; the
 * same values as OrcaSlicer's own defaults.
 */
export const DEFAULT_OVERRIDES = { infill: 15, wallLoops: 2, supports: false };

/**
 * The editor's slice settings (#109), like "Re-slice with…" (#21): printer, nozzle, process and
 * filament profile with the same starting values and fallbacks, plus infill, walls and supports.
 * The editor page does the slicing; this card says what with.
 */
@Component({
  selector: 'app-slice-settings',
  templateUrl: './slice-settings.html',
})
export class SliceSettings {
  private readonly slicer = inject(WebSlicerService);

  readonly source = input.required<EditorSource>();
  /** While a slice is being queued. */
  readonly busy = input(false);
  /** How many filament slots the editor has; the project's filaments need the project's count (#110). */
  readonly slotCount = input(1);

  /** The chosen printer's bed, also for the printer the card starts with. */
  readonly bedChanged = output<PreviewBed>();
  /** Anything was changed: an earlier result no longer matches. */
  readonly changed = output<void>();
  readonly sliceRequested = output<EditorSliceSettings>();
  /** Whether slots are picked from Spoolman, once the options are loaded. */
  readonly filamentSelectionChanged = output<boolean>();

  protected readonly options = signal<EditorSliceOptions | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadError = signal<string | null>(null);
  protected readonly printerId = signal<number | null>(null);
  protected readonly nozzle = signal<number | null>(null);
  /** `PROJECT_OWN` for the project's own settings. */
  protected readonly process = signal<string>(PROJECT_OWN);
  /** A listed profile, `PROJECT_FILAMENTS`, or anything while the user is still searching. */
  protected readonly filament = signal<string>('');
  protected readonly profiles = signal<SlicerProfiles | null>(null);
  protected readonly profilesLoading = signal(false);
  protected readonly profilesError = signal<string | null>(null);
  protected readonly infill = signal<number | null>(null);
  protected readonly wallLoops = signal<number | null>(null);
  protected readonly supports = signal(false);

  protected readonly projectOwn = PROJECT_OWN;
  protected readonly projectFilaments = PROJECT_FILAMENTS;
  protected readonly formatNozzle = formatNozzle;

  protected readonly printer = computed((): EditorPrinter | null => {
    const options = this.options();
    if (!options) {
      return null;
    }
    return (
      options.printers.find((printer) => {
        return printer.id === this.printerId();
      }) ?? null
    );
  });

  /** The project's own process only on the printer and nozzle it was made for (backend checks too). */
  protected readonly ownSettingsPossible = computed(() => {
    const options = this.options();
    const printer = this.printer();
    if (!options?.project || !printer || !options.projectPrinter) {
      return false;
    }
    return (
      printer.model.toLowerCase() === options.projectPrinter.trim().toLowerCase() &&
      options.projectNozzle === this.nozzle()
    );
  });

  protected readonly projectFilamentsPossible = computed(() => {
    const options = this.options();
    return (options?.project ?? false) && options?.projectSlots === this.slotCount();
  });

  protected readonly filamentValid = computed(() => {
    const filament = this.filament();
    if (filament === PROJECT_FILAMENTS) {
      return this.projectFilamentsPossible();
    }
    return this.profiles()?.filaments.includes(filament) ?? false;
  });

  protected readonly filamentError = computed(() => {
    if (!this.profiles() || this.filament().trim() === '' || this.filamentValid()) {
      return null;
    }
    const options = this.options();
    if (this.filament() === PROJECT_FILAMENTS && options?.project) {
      const slots = options.projectSlots;
      return `The project's filaments need its ${slots} filament slots; choose a filament profile`;
    }
    return 'Choose a filament profile from the list';
  });

  protected readonly overridesValid = computed(() => {
    const infill = this.infill();
    const wallLoops = this.wallLoops();
    return (
      infill !== null &&
      infill >= 0 &&
      infill <= 100 &&
      wallLoops !== null &&
      wallLoops >= 0 &&
      wallLoops <= 100
    );
  });

  protected readonly canSlice = computed(() => {
    if (!this.printer() || this.nozzle() === null || this.profilesLoading() || this.busy()) {
      return false;
    }
    if (!this.profiles() || !this.overridesValid()) {
      return false;
    }
    if (this.process() === PROJECT_OWN && !this.ownSettingsPossible()) {
      return false;
    }
    return this.filamentValid();
  });

  constructor() {
    effect(() => {
      const source = this.source();
      untracked(() => {
        this.load(source);
      });
    });
  }

  /** Another printer: its default nozzle (or the same size if it has one), bed and profiles. */
  protected onPrinterChange(value: string): void {
    this.printerId.set(Number(value));
    const printer = this.printer();
    if (!printer) {
      return;
    }
    if (!printer.ownedNozzles.includes(this.nozzle() ?? -1)) {
      this.nozzle.set(printer.defaultNozzle);
    }
    this.bedChanged.emit(printer.bed);
    this.changed.emit();
    this.loadProfiles();
  }

  protected onNozzleChange(value: string): void {
    this.nozzle.set(Number(value));
    this.changed.emit();
    this.loadProfiles();
  }

  protected onProcessChange(value: string): void {
    this.process.set(value);
    this.changed.emit();
    this.loadOverrides();
  }

  protected onFilamentInput(value: string): void {
    this.filament.set(value);
    this.changed.emit();
  }

  protected onInfillInput(value: string): void {
    this.infill.set(wholeNumber(value));
    this.changed.emit();
  }

  protected onWallLoopsInput(value: string): void {
    this.wallLoops.set(wholeNumber(value));
    this.changed.emit();
  }

  protected toggleSupports(): void {
    this.supports.update(toggle);
    this.changed.emit();
  }

  protected slice(): void {
    const infill = this.infill();
    const wallLoops = this.wallLoops();
    if (!this.canSlice() || infill === null || wallLoops === null) {
      return;
    }
    const projectSettings = this.process() === PROJECT_OWN;
    const projectFilaments = this.filament() === PROJECT_FILAMENTS;
    this.sliceRequested.emit({
      printerId: this.printerId(),
      nozzle: this.nozzle(),
      projectSettings,
      process: valueUnless(projectSettings, this.process()),
      projectFilaments,
      filament: valueUnless(projectFilaments, this.filament()),
      overrides: { infill, wallLoops, supports: this.supports() },
    });
  }

  private load(source: EditorSource): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.slicer.getSliceOptions(source).subscribe({
      next: (options) => {
        this.options.set(options);
        this.loading.set(false);
        this.filamentSelectionChanged.emit(options.filamentSelection);
        if (options.printers.length === 0) {
          this.loadError.set('Add a printer with nozzles and profiles in Settings first.');
          return;
        }
        const start = options.start;
        this.printerId.set(start.printerId ?? options.printers[0].id);
        this.nozzle.set(start.nozzle ?? this.printer()?.defaultNozzle ?? null);
        this.process.set(startValue(start.projectSettings, start.process, PROJECT_OWN));
        this.filament.set(startValue(start.projectFilaments, start.filament, PROJECT_FILAMENTS));
        const printer = this.printer();
        if (printer) {
          this.bedChanged.emit(printer.bed);
        }
        this.loadProfiles();
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.loadError.set(errorMessage(err, 'Could not load the slice settings.'));
      },
    });
  }

  private loadProfiles(): void {
    const printer = this.printer();
    const nozzle = this.nozzle();
    if (!printer || nozzle === null) {
      return;
    }
    this.profiles.set(null);
    this.profilesError.set(null);
    this.profilesLoading.set(true);
    this.slicer.getProfiles(printer.id, nozzle).subscribe({
      next: (profiles) => {
        this.profilesLoading.set(false);
        this.profiles.set(profiles);
        this.pickProfiles(printer, profiles);
        this.loadOverrides();
      },
      error: (err: unknown) => {
        this.profilesLoading.set(false);
        this.profilesError.set(errorMessage(err, 'Could not load the profiles from the slicer.'));
      },
    });
  }

  /**
   * A project starts from the designer's values, like "Re-slice with…" keeps them; other files
   * from the chosen process profile.
   */
  private loadOverrides(): void {
    const projectOverrides = this.options()?.projectOverrides ?? null;
    if (projectOverrides) {
      this.setOverrides(projectOverrides);
      return;
    }
    const process = this.process();
    if (process === PROJECT_OWN) {
      return;
    }
    this.slicer.getProcessOverrides(process).subscribe({
      next: (overrides) => {
        this.setOverrides(overrides);
      },
      error: () => {
        this.setOverrides({ infill: null, wallLoops: null, supports: null });
      },
    });
  }

  private setOverrides(overrides: SliceOverrides): void {
    this.infill.set(overrides.infill ?? DEFAULT_OVERRIDES.infill);
    this.wallLoops.set(overrides.wallLoops ?? DEFAULT_OVERRIDES.wallLoops);
    this.supports.set(overrides.supports ?? DEFAULT_OVERRIDES.supports);
  }

  /**
   * Keeps the chosen profiles where they still fit, else falls back: the project's own where
   * possible, else the printer's own profile, else the first one listed.
   */
  private pickProfiles(printer: EditorPrinter, profiles: SlicerProfiles): void {
    this.process.set(
      pick(
        this.process(),
        profiles.processes,
        this.ownSettingsPossible(),
        printer.process,
        PROJECT_OWN,
      ),
    );
    this.filament.set(
      pick(
        this.filament(),
        profiles.filaments,
        this.projectFilamentsPossible(),
        printer.filament,
        PROJECT_FILAMENTS,
      ),
    );
  }
}

/**
 * @param projectOwn the value that stands for the project's own settings / filaments; also
 *                   what is left when nothing fits (the user then has to choose)
 */
export function pick(
  current: string,
  available: string[],
  projectOwnPossible: boolean,
  printerDefault: string | null,
  projectOwn: string,
): string {
  if (current === projectOwn && projectOwnPossible) {
    return current;
  }
  if (current !== projectOwn && available.includes(current)) {
    return current;
  }
  if (projectOwnPossible) {
    return projectOwn;
  }
  if (printerDefault && available.includes(printerDefault)) {
    return printerDefault;
  }
  return available[0] ?? projectOwn;
}

/** A whole number typed in a field; null when it isn't one. */
export function wholeNumber(value: string): number | null {
  const trimmed = value.trim();
  if (!/^\d+$/.test(trimmed)) {
    return null;
  }
  return Number(trimmed);
}

function startValue(projectOwn: boolean, value: string | null, projectOwnValue: string): string {
  if (projectOwn || value === null) {
    return projectOwnValue;
  }
  return value;
}

function valueUnless(projectOwn: boolean, value: string): string | null {
  if (projectOwn) {
    return null;
  }
  return value;
}

function toggle(value: boolean): boolean {
  return !value;
}
