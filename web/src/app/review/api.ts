import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

// ---- Extraction: the takeoff proposed by the model, checked in code, reviewed by a person ----

export type TakeoffStatus = 'EXTRACTING' | 'REVIEW' | 'APPROVED' | 'FAILED';
export type ItemStatus = 'READY' | 'NEEDS_REVIEW' | 'APPROVED' | 'REJECTED';

export interface Flag {
  code: string;
  /** A blocking flag stops approval until the item is corrected or overridden with a note. */
  blocking: boolean;
  message: string;
}

export interface ItemEdit {
  at: string;
  by: string;
  field: string;
  from: unknown;
  to: unknown;
  note: string | null;
}

export interface TakeoffItem {
  id: string;
  itemRef: string | null;
  specSection: string;
  description: string;
  material: string;
  gauge: number | null;
  finish: string | null;
  quantity: number;
  unit: string;
  isAlternate: boolean;
  /** Where the model says it read this item. Code has already checked the quote against the page. */
  source: { page: number; quote: string };
  modelConfidence: number;
  flags: Flag[];
  status: ItemStatus;
  edits: ItemEdit[];
  /** Sent back with a change as expectedVersion, so a change made from a stale view is refused. */
  version: number;
}

export interface ExtractionRun {
  provider: string;
  model: string;
  promptVersion: string;
  extractedAt: string;
  durationMs: number | null;
  notes: string[];
  rejected: { raw: unknown; reasons: string[] }[];
}

export interface Takeoff {
  documentId: string;
  filename: string;
  status: TakeoffStatus;
  error: string | null;
  extraction: ExtractionRun | null;
  items: TakeoffItem[];
  version: number;
}

/** The fields an estimator may correct. Everything else on an item is the model's record. */
export type ItemPatch = Partial<
  Pick<TakeoffItem, 'specSection' | 'description' | 'material' | 'gauge' | 'finish' | 'quantity' | 'unit' | 'isAlternate'>
> & { note?: string };

export const MATERIALS = ['aluminum', 'galvalume_steel', 'galvanized_steel', 'stainless_steel', 'copper', 'zinc', 'acm', 'other'];
export const UNITS = ['SF', 'LF', 'EA', 'SQ', 'LS'];

type Versioned = Pick<TakeoffItem, 'id' | 'version'>;
const body = (expectedVersion: number, note?: string) => (note ? { expectedVersion, note } : { expectedVersion });

@Injectable({ providedIn: 'root' })
export class TakeoffService {
  private readonly http = inject(HttpClient);
  private url(documentId: string, rest = ''): string {
    return `/api/extraction/takeoffs/${documentId}${rest}`;
  }

  get(documentId: string): Observable<Takeoff> {
    return this.http.get<Takeoff>(this.url(documentId));
  }
  // Every change says which version it was decided on. If the row has moved on, the server
  // answers 409 instead of applying a decision made on values that are no longer there.
  updateItem(documentId: string, item: Versioned, patch: ItemPatch): Observable<Takeoff> {
    return this.http.patch<Takeoff>(this.url(documentId, `/items/${item.id}`), { ...patch, expectedVersion: item.version });
  }
  approveItem(documentId: string, item: Versioned, note?: string): Observable<Takeoff> {
    return this.http.post<Takeoff>(this.url(documentId, `/items/${item.id}/approve`), body(item.version, note));
  }
  rejectItem(documentId: string, item: Versioned, note?: string): Observable<Takeoff> {
    return this.http.post<Takeoff>(this.url(documentId, `/items/${item.id}/reject`), body(item.version, note));
  }
  approve(documentId: string, expectedVersion: number): Observable<Takeoff> {
    return this.http.post<Takeoff>(this.url(documentId, '/approve'), { expectedVersion });
  }
  reextract(documentId: string): Observable<Takeoff> {
    return this.http.post<Takeoff>(this.url(documentId, '/extract'), {});
  }
}

// ---- Search: passages found by keyword and by meaning, and answers checked against them ----

export interface SearchHit {
  passageId: string;
  documentId: string;
  filename: string;
  page: number;
  section: string | null;
  heading: string;
  text: string;
  /** Character offsets of the passage in its page text. */
  start: number;
  end: number;
  score: number;
  matched: string[];
  /** Where the hit stood in each ranking before they were merged; null when that ranking missed it. */
  retrieval: { keywordRank: number | null; vectorRank: number | null; similarity: number | null };
}

export interface SearchResult {
  mode: 'KEYWORD' | 'HYBRID';
  fallbackReason: string | null;
  hits: SearchHit[];
}

export interface Citation {
  passageId: string | null;
  documentId: string;
  filename: string;
  page: number;
  section: string | null;
  heading: string;
  quote: string;
  /** True when code found the quote in a retrieved passage. */
  verified: boolean;
}

export interface Answer {
  question: string;
  status: 'ANSWERED' | 'UNVERIFIED' | 'NOT_IN_DOCUMENTS';
  answer: string | null;
  citations: Citation[];
  problems: string[];
  hits: SearchHit[];
  searchMode: 'KEYWORD' | 'HYBRID';
  provider: string;
  model: string;
  promptVersion: string;
}

@Injectable({ providedIn: 'root' })
export class SearchService {
  private readonly http = inject(HttpClient);

  search(query: string, documentId: string): Observable<SearchResult> {
    return this.http.get<SearchResult>('/api/search/passages', { params: { q: query, documentId } });
  }
  ask(question: string, documentId: string): Observable<Answer> {
    return this.http.post<Answer>('/api/search/ask', { question, documentId });
  }
}

// ---- Sync: the approved takeoff on its way into accounting ----

export interface SyncJob {
  documentId: string;
  projectName: string;
  approvedBy: string | null;
  status: 'PENDING' | 'ACCEPTED' | 'POSTED' | 'FAILED';
  lineCount: number;
  attempts: number;
  nextAttemptAt: string | null;
  estimateId: string | null;
  lastError: string | null;
  idempotencyKey: string;
  history: { at: string; event: string }[];
}

@Injectable({ providedIn: 'root' })
export class SyncService {
  private readonly http = inject(HttpClient);

  get(documentId: string): Observable<SyncJob> {
    return this.http.get<SyncJob>(`/api/sync/jobs/${documentId}`);
  }
  retry(documentId: string): Observable<SyncJob> {
    return this.http.post<SyncJob>(`/api/sync/jobs/${documentId}/retry`, {});
  }
}
