import { Component, computed, input } from '@angular/core';
import { EditorSlice, EditorSliceFilament } from '../../../../core/models/web-slicer.model';
import { formatDuration, formatGrams } from '../../../../shared/format/model-info-display';
import { formatPrice } from '../../../../shared/format/price';

/**
 * What the editor's last slice gives (#109): waiting, slicing, failed, or grams, time and
 * filaments per plate with the total and the price of one copy. Marked when the arrangement or
 * the settings changed since.
 */
@Component({
  selector: 'app-slice-result',
  templateUrl: './slice-result.html',
  styleUrl: './slice-result.css',
})
export class SliceResult {
  readonly slice = input<EditorSlice | null>(null);
  /** Edited (or other settings chosen) since this slice was asked for. */
  readonly outdated = input(false);
  /** Queuing the slice failed (invalid choice, slicer unreachable). */
  readonly requestError = input<string | null>(null);

  protected readonly formatGrams = formatGrams;
  protected readonly formatDuration = formatDuration;
  protected readonly filamentTitle = filamentTitle;

  /** "~ €1.23", or null without a price. */
  protected readonly price = computed(() => {
    const slice = this.slice();
    if (!slice?.price || !slice.currency) {
      return null;
    }
    return `~ ${formatPrice(slice.price.amount, slice.currency)}`;
  });
}

/** "Slot 2 · PLA · 12.5 g": what a swatch stands for. */
export function filamentTitle(filament: EditorSliceFilament): string {
  const parts: string[] = [];
  if (filament.slot !== null) {
    parts.push(`Slot ${filament.slot}`);
  }
  if (filament.type) {
    parts.push(filament.type);
  }
  if (filament.grams !== null) {
    parts.push(formatGrams(filament.grams));
  }
  return parts.join(' · ');
}
