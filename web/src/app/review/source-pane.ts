import { HttpClient } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, computed, effect, inject, input, model, signal, viewChild } from '@angular/core';
import { DocumentDetail } from '../documents/document.service';
import { Highlight, segments } from './highlight';

/**
 * The document itself, beside the takeoff. Whatever is selected on the right (an item, a search
 * hit, a citation) is marked here in the page text, so every number can be checked at its source.
 */
@Component({
  selector: 'app-source-pane',
  templateUrl: './source-pane.html',
  styleUrl: './source-pane.css',
})
export class SourcePane {
  private readonly http = inject(HttpClient);

  readonly document = input.required<DocumentDetail>();
  readonly page = model(1);
  readonly highlight = input<Highlight | null>(null);

  protected readonly view = signal<'text' | 'image'>('text');
  protected readonly imageUrl = signal<string | null>(null);
  protected readonly imageError = signal(false);
  private readonly mark = viewChild<ElementRef<HTMLElement>>('mark');

  protected readonly current = computed(() => this.document().pages.find((p) => p.page === this.page()) ?? null);
  protected readonly marked = computed(() => {
    const highlight = this.highlight();
    return segments(this.current()?.text ?? '', highlight?.page === this.page() ? highlight : null);
  });

  constructor() {
    // The page image needs the bearer token, so it is fetched as a blob, not by an <img src>.
    effect((onCleanup) => {
      if (this.view() !== 'image') return;
      const url = `/api/ingestion/documents/${this.document().id}/pages/${this.page()}/image`;
      this.imageUrl.set(null);
      this.imageError.set(false);
      const request = this.http.get(url, { responseType: 'blob' }).subscribe({
        next: (blob) => this.imageUrl.set(URL.createObjectURL(blob)),
        error: () => this.imageError.set(true),
      });
      onCleanup(() => request.unsubscribe());
    });
    effect((onCleanup) => {
      const url = this.imageUrl();
      onCleanup(() => url && URL.revokeObjectURL(url));
    });
    // A new selection switches to the text view (where it can be marked) and scrolls to it.
    effect(() => {
      if (this.highlight()) this.view.set('text');
    });
    effect(() => this.mark()?.nativeElement.scrollIntoView?.({ block: 'center', behavior: 'smooth' }));
    inject(DestroyRef).onDestroy(() => {
      const url = this.imageUrl();
      if (url) URL.revokeObjectURL(url);
    });
  }
}
