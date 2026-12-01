import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { problemDetail } from '../documents/document.service';
import { Answer, Citation, SearchHit, SearchResult, SearchService } from './api';
import { Highlight } from './highlight';

/** Questions the sample documents have recorded answers for, so the demo works with no API key. */
const SAMPLE_QUESTIONS: Record<string, string[]> = {
  roof: [
    'How long is the finish warranty?',
    'What gauge are the standing seam roof panels?',
    'Is the snow guard alternate in the base bid?',
    'How many LF of ridge cap?',
    'What is the fire rating of the roof panels?',
  ],
  wall: ['How thick are the insulated wall panels?', 'Who is the wall panel manufacturer?'],
};

/**
 * Search the document, or ask it a question. An answer is only shown as answered when code has
 * found every quote in a retrieved passage; otherwise the reason is shown instead.
 */
@Component({
  selector: 'app-ask-panel',
  imports: [FormsModule],
  templateUrl: './ask-panel.html',
  styleUrl: './ask-panel.css',
})
export class AskPanel {
  private readonly api = inject(SearchService);

  readonly documentId = input.required<string>();
  readonly filename = input('');
  /** Asks the source pane to show a passage or a quote. */
  readonly show = output<Highlight>();

  protected readonly query = signal('');
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly answer = signal<Answer | null>(null);
  protected readonly result = signal<SearchResult | null>(null);

  protected readonly samples = computed(() => {
    const name = this.filename().toLowerCase();
    return Object.entries(SAMPLE_QUESTIONS).find(([key]) => name.includes(key))?.[1] ?? [];
  });
  protected readonly hits = computed<SearchHit[]>(() => this.answer()?.hits ?? this.result()?.hits ?? []);
  protected readonly mode = computed(() => this.answer()?.searchMode ?? this.result()?.mode ?? null);
  protected readonly statusPill = { ANSWERED: 'pill-ok', UNVERIFIED: 'pill-block', NOT_IN_DOCUMENTS: 'pill-quiet' } as const;
  protected readonly statusLabel = {
    ANSWERED: 'Answered, every quote found on the page',
    UNVERIFIED: 'Not verified',
    NOT_IN_DOCUMENTS: 'Not in the document',
  } as const;

  protected run(kind: 'ask' | 'search', text = this.query()): void {
    const query = text.trim();
    if (!query || this.busy()) return;
    this.query.set(query);
    this.busy.set(true);
    this.error.set(null);
    this.answer.set(null);
    this.result.set(null);
    const done = { error: (e: unknown) => (this.busy.set(false), this.error.set(problemDetail(e))) };
    if (kind === 'ask') {
      this.api.ask(query, this.documentId()).subscribe({ next: (a) => (this.busy.set(false), this.answer.set(a)), ...done });
    } else {
      this.api.search(query, this.documentId()).subscribe({ next: (r) => (this.busy.set(false), this.result.set(r)), ...done });
    }
  }

  protected showHit(hit: SearchHit): void {
    this.show.emit({ page: hit.page, start: hit.start, end: hit.end, label: `Passage: ${hit.heading}` });
  }

  protected showCitation(citation: Citation): void {
    this.show.emit({ page: citation.page, quote: citation.quote, label: 'Quoted in the answer' });
  }

  protected how(hit: SearchHit): string {
    const { keywordRank, vectorRank, similarity } = hit.retrieval;
    const parts = [];
    if (keywordRank) parts.push(`keyword #${keywordRank}`);
    if (vectorRank) parts.push(`meaning #${vectorRank}${similarity === null ? '' : ` (${similarity.toFixed(2)})`}`);
    return parts.join(' · ');
  }
}
