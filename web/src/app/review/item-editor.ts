import { DatePipe } from '@angular/common';
import { Component, computed, input, linkedSignal, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ItemPatch, MATERIALS, TakeoffItem, UNITS } from './api';

type Fields = Pick<TakeoffItem, 'specSection' | 'description' | 'material' | 'gauge' | 'finish' | 'quantity' | 'unit' | 'isAlternate'>;
const FIELD_NAMES = ['specSection', 'description', 'material', 'gauge', 'finish', 'quantity', 'unit', 'isAlternate'] as const;

/**
 * One line item: what the model proposed, why it was flagged, and the estimator's decision.
 * Only changed fields are sent, and the server keeps the model's original value with each edit.
 */
@Component({
  selector: 'app-item-editor',
  imports: [FormsModule, DatePipe],
  templateUrl: './item-editor.html',
  styleUrl: './item-editor.css',
})
export class ItemEditor {
  readonly item = input.required<TakeoffItem>();
  /** False once the takeoff is approved: the item is then shown, not edited. */
  readonly editable = input(true);
  readonly busy = input(false);

  readonly save = output<ItemPatch>();
  readonly approve = output<string | undefined>();
  readonly reject = output<string | undefined>();

  protected readonly materials = MATERIALS;
  protected readonly units = UNITS;

  /** A working copy, reset whenever another item is selected or the server sends this one back. */
  protected readonly form = linkedSignal<Fields>(() => {
    const { specSection, description, material, gauge, finish, quantity, unit, isAlternate } = this.item();
    return { specSection, description, material, gauge, finish, quantity, unit, isAlternate };
  });
  protected readonly note = linkedSignal(() => (this.item().id, ''));

  protected readonly changes = computed<ItemPatch>(() => {
    const item = this.item();
    const form = this.form();
    const patch: Record<string, unknown> = {};
    for (const name of FIELD_NAMES) {
      const value = name === 'finish' && form.finish === '' ? null : form[name];
      if (value !== item[name]) patch[name] = value;
    }
    return patch as ItemPatch;
  });
  protected readonly dirty = computed(() => Object.keys(this.changes()).length > 0);
  protected readonly blocking = computed(() => this.item().flags.filter((flag) => flag.blocking));
  /**
   * A blocked item needs a written reason to be approved. A correction that really fixes it needs
   * none: the server checks an edit against the page again, and the flag is gone when it passes.
   */
  protected readonly needsOverride = computed(() => this.blocking().length > 0 && this.note().trim() === '');

  protected set<K extends keyof Fields>(name: K, value: Fields[K]): void {
    this.form.update((form) => ({ ...form, [name]: value }));
  }

  protected onSave(): void {
    const note = this.note().trim();
    this.save.emit(note ? { ...this.changes(), note } : this.changes());
  }

  protected show(value: unknown): string {
    return value === null || value === undefined || value === '' ? 'none' : String(value);
  }
}
