import { Component, computed, inject, input, output } from '@angular/core';
import { FilamentChoiceInput, FilamentSlot } from '../../../../core/models/spoolman.model';
import { FilamentPicker } from '../../../requests/request-detail/filament-picker/filament-picker';
import { SpoolmanFilamentsService } from '../../../requests/spoolman-filaments.service';
import { EditorSlot, MAX_SLOTS, spoolmanSlot, typeOptions } from '../editor-slots';

/** The colour a slot without one starts with in the colour picker. */
const NEUTRAL_PICK = '#808080';

/** A slot that changed: its number (1-based) and what it is now. */
export interface SlotChange {
  slot: number;
  value: EditorSlot;
}

/** A row of the list. */
interface SlotRow {
  number: number;
  slot: EditorSlot;
  /** For the Spoolman picker: the slot's material and colour. */
  pickerSlot: FilamentSlot;
  label: string;
  removable: boolean;
  /** Why the slot can't be removed, shown on its remove button. */
  removeHint: string;
}

/**
 * The editor's filament slots (#110): what each slot is printed with. With Spoolman colour selection
 * a slot is one of Spoolman's filaments; without it a material and a colour. Only a slot no part
 * uses can be removed, and none up to the highest slot the file's painting uses (#121).
 */
@Component({
  selector: 'app-filament-slots',
  imports: [FilamentPicker],
  templateUrl: './filament-slots.html',
  styleUrl: './filament-slots.css',
})
export class FilamentSlots {
  private readonly filamentsService = inject(SpoolmanFilamentsService);

  readonly slots = input.required<EditorSlot[]>();
  /** The slots (1-based) a part of some object is printed with. */
  readonly usedSlots = input<number[]>([]);
  /** The highest slot the file's colour painting uses; 0 without painting. */
  readonly paintedUpTo = input(0);
  /** Slots are picked from Spoolman. */
  readonly filamentSelection = input(false);
  readonly added = output<void>();
  /** The number of the slot that was removed. */
  readonly removed = output<number>();
  readonly slotChanged = output<SlotChange>();

  protected readonly types = computed(() => {
    return typeOptions(this.slots());
  });

  protected readonly canAdd = computed(() => {
    return this.slots().length < MAX_SLOTS;
  });

  protected readonly rows = computed((): SlotRow[] => {
    const slots = this.slots();
    const used = this.usedSlots();
    const paintedUpTo = this.paintedUpTo();
    return slots.map((slot, index) => {
      const number = index + 1;
      const painted = number <= paintedUpTo;
      return {
        number,
        slot,
        pickerSlot: {
          wholeItem: true,
          plateIndex: null,
          originalType: slot.type,
          originalColor: slot.color,
        },
        label: slotLabel(slot),
        removable: slots.length > 1 && !used.includes(number) && !painted,
        removeHint: removeHintFor(painted),
      };
    });
  });

  protected readonly maxSlots = MAX_SLOTS;

  protected colorOf(slot: EditorSlot): string {
    return slot.color ?? NEUTRAL_PICK;
  }

  protected add(): void {
    if (this.canAdd()) {
      this.added.emit();
    }
  }

  protected remove(row: SlotRow): void {
    if (row.removable) {
      this.removed.emit(row.number);
    }
  }

  /** A Spoolman filament was picked; it sets the slot's colour and material too. */
  protected onChosen(number: number, choice: FilamentChoiceInput): void {
    const filament = this.filamentsService.filaments()?.find((entry) => {
      return entry.id === choice.spoolmanFilamentId;
    });
    if (filament) {
      this.slotChanged.emit({ slot: number, value: spoolmanSlot(filament) });
    }
  }

  protected setType(number: number, type: string): void {
    const slot = this.slots()[number - 1];
    let value: string | null = null;
    if (type !== '') {
      value = type;
    }
    this.slotChanged.emit({ slot: number, value: { ...manual(slot), type: value } });
  }

  protected setColor(number: number, color: string): void {
    const slot = this.slots()[number - 1];
    this.slotChanged.emit({ slot: number, value: { ...manual(slot), color: color.toUpperCase() } });
  }
}

/** A slot set by hand: no longer a Spoolman filament. */
function manual(slot: EditorSlot): EditorSlot {
  return { ...slot, spoolmanFilamentId: null, name: null };
}

/** "Acme PLA Basic", else "PLA #FF0000", else "Unknown filament". */
export function slotLabel(slot: EditorSlot): string {
  if (slot.name) {
    return slot.name;
  }
  const parts: string[] = [];
  if (slot.type) {
    parts.push(slot.type);
  }
  if (slot.color) {
    parts.push(slot.color);
  }
  if (parts.length === 0) {
    return 'Unknown filament';
  }
  return parts.join(' ');
}

/** The remove button's hint: a slot up to the painted ones keeps its number for the painting. */
function removeHintFor(painted: boolean): string {
  if (painted) {
    return "The file's colour painting uses this slot or a later one, so it keeps its number";
  }
  return 'Only a slot no part uses can be removed';
}
