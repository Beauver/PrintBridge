import { Component, computed, input } from '@angular/core';
import { EditorSlice } from '../../../../core/models/web-slicer.model';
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

  /** "~ €1.23", or null without a price. */
  protected readonly price = computed(() => {
    const slice = this.slice();
    if (!slice?.price || !slice.currency) {
      return null;
    }
    return `~ ${formatPrice(slice.price.amount, slice.currency)}`;
  });
}
