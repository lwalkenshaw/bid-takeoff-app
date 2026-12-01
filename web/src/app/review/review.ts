import { Component, DestroyRef, computed, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { DocumentDetail, DocumentService, problemDetail } from '../documents/document.service';
import { ItemPatch, Takeoff, TakeoffItem, TakeoffService } from './api';
import { AskPanel } from './ask-panel';
import { Highlight } from './highlight';
import { ItemEditor } from './item-editor';
import { SourcePane } from './source-pane';
import { SyncPanel } from './sync-panel';

/**
 * The review screen: the document on the left, what the model made of it on the right. Selecting
 * anything on the right marks its source on the left, so nothing is approved on trust.
 */
@Component({
  selector: 'app-review',
  imports: [RouterLink, SourcePane, ItemEditor, AskPanel, SyncPanel],
  templateUrl: './review.html',
  styleUrl: './review.css',
})
export class Review {
  private readonly documents = inject(DocumentService);
  private readonly takeoffs = inject(TakeoffService);
  private timer?: ReturnType<typeof setTimeout>;

  /** The route's :id, bound by the router. */
  readonly id = input.required<string>();

  protected readonly document = signal<DocumentDetail | null>(null);
  protected readonly takeoff = signal<Takeoff | null>(null);
  protected readonly waiting = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly tab = signal<'takeoff' | 'ask'>('takeoff');
  protected readonly page = signal(1);
  protected readonly highlight = signal<Highlight | null>(null);
  protected readonly selectedId = signal<string | null>(null);

  protected readonly selected = computed(() => this.takeoff()?.items.find((item) => item.id === this.selectedId()) ?? null);
  protected readonly counts = computed(() => {
    const items = this.takeoff()?.items ?? [];
    const of = (...statuses: TakeoffItem['status'][]) => items.filter((item) => statuses.includes(item.status)).length;
    return {
      total: items.length,
      open: of('READY', 'NEEDS_REVIEW'),
      approved: of('APPROVED'),
      rejected: of('REJECTED'),
      blocked: items.filter((i) => i.status === 'NEEDS_REVIEW' && i.flags.some((f) => f.blocking)).length,
    };
  });
  protected readonly editable = computed(() => this.takeoff()?.status === 'REVIEW');
  protected readonly canApprove = computed(() => this.editable() && this.counts().open === 0 && this.counts().approved > 0);
  protected readonly statusPill = { READY: 'pill-quiet', NEEDS_REVIEW: 'pill-warn', APPROVED: 'pill-ok', REJECTED: 'pill-block' } as const;
  protected readonly statusLabel = { READY: 'ready', NEEDS_REVIEW: 'needs review', APPROVED: 'approved', REJECTED: 'rejected' } as const;

  constructor() {
    effect(() => {
      const id = this.id();
      this.document.set(null);
      this.takeoff.set(null);
      this.selectedId.set(null);
      this.highlight.set(null);
      this.error.set(null);
      this.documents.get(id).subscribe({ next: (d) => this.document.set(d), error: (e) => this.error.set(problemDetail(e)) });
      this.loadTakeoff(id);
    });
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  /**
   * Extraction hears about a new document by message, so right after an upload there may be no
   * takeoff yet (404), or one still being extracted. Both are waited out.
   */
  private loadTakeoff(id: string): void {
    clearTimeout(this.timer);
    this.takeoffs.get(id).subscribe({
      next: (takeoff) => {
        this.takeoff.set(takeoff);
        this.waiting.set(takeoff.status === 'EXTRACTING');
        if (takeoff.status === 'EXTRACTING') this.timer = setTimeout(() => this.loadTakeoff(id), 1500);
      },
      error: (e) => {
        if (e?.status === 404) {
          this.waiting.set(true);
          this.timer = setTimeout(() => this.loadTakeoff(id), 1500);
        } else {
          this.waiting.set(false);
          this.error.set(problemDetail(e));
        }
      },
    });
  }

  protected select(item: TakeoffItem): void {
    this.selectedId.set(item.id);
    this.show({ page: item.source.page, quote: item.source.quote, label: `Source of ${item.itemRef ?? item.description}` });
  }

  protected show(highlight: Highlight): void {
    this.page.set(highlight.page);
    this.highlight.set(highlight);
  }

  protected onPage(page: number): void {
    this.page.set(page);
  }

  protected save(item: TakeoffItem, patch: ItemPatch): void {
    this.apply(this.takeoffs.updateItem(this.id(), item, patch));
  }
  protected approveItem(item: TakeoffItem, note?: string): void {
    this.apply(this.takeoffs.approveItem(this.id(), item, note), true);
  }
  protected rejectItem(item: TakeoffItem, note?: string): void {
    this.apply(this.takeoffs.rejectItem(this.id(), item, note), true);
  }
  protected approveTakeoff(): void {
    this.apply(this.takeoffs.approve(this.id(), this.takeoff()?.version ?? 0));
  }
  protected reextract(): void {
    this.selectedId.set(null);
    this.highlight.set(null);
    this.apply(this.takeoffs.reextract(this.id()), false, () => this.loadTakeoff(this.id()));
  }

  /** Every change answers with the whole takeoff, which replaces what is on screen. */
  private apply(request: Observable<Takeoff>, advance = false, then?: () => void): void {
    this.busy.set(true);
    this.error.set(null);
    request.subscribe({
      next: (takeoff) => {
        this.busy.set(false);
        this.takeoff.set(takeoff);
        if (advance) this.selectNextOpen(takeoff);
        then?.();
      },
      error: (e) => {
        this.busy.set(false);
        this.error.set(problemDetail(e));
        // 409: someone else changed the takeoff first. Show what it looks like now, so the
        // reviewer decides again on the real values; the message says why nothing was saved.
        if (e?.status === 409) this.loadTakeoff(this.id());
      },
    });
  }

  /** After a decision, move on to the next item that still needs one. */
  private selectNextOpen(takeoff: Takeoff): void {
    const next = takeoff.items.find((item) => item.status === 'READY' || item.status === 'NEEDS_REVIEW');
    if (next) this.select(next);
  }

  protected material(item: TakeoffItem): string {
    return [item.material.replaceAll('_', ' '), item.gauge ? `${item.gauge} ga` : null, item.finish].filter(Boolean).join(', ');
  }
}
