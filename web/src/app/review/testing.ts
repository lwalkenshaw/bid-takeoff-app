import { DocumentDetail } from '../documents/document.service';
import { Answer, SearchHit, SyncJob, Takeoff, TakeoffItem } from './api';

/** Test data shaped like the roof sample: one clean row, one blocked row, one alternate. */
export const DOC: DocumentDetail = {
  id: 'doc_1', filename: 'spec-07-41-13-roof-panels.pdf', sha256: 'abc', uploadedAt: '2026-11-30T20:00:00Z',
  uploadedBy: 'estimator', status: 'READY', error: null,
  pages: [
    { page: 1, text: '1.4 WARRANTY. Manufacturer\'s 20 year finish warranty.', method: 'TEXT', ocrConfidence: null, rawOcrConfidence: null },
    { page: 2, text: ' R-1   07 41 13   Standing seam roof panels   24   12,450   SF\n R-2   07 41 13   Panel ridge cap   24   310   LF', method: 'OCR', ocrConfidence: 75, rawOcrConfidence: 66.1 },
  ],
};

export function item(overrides: Partial<TakeoffItem> = {}): TakeoffItem {
  return {
    id: 'doc_1-i1', itemRef: 'R-1', specSection: '07 41 13', description: 'Standing seam roof panels',
    material: 'galvalume_steel', gauge: 24, finish: 'PVDF', quantity: 12450, unit: 'SF', isAlternate: false,
    source: { page: 2, quote: 'R-1 07 41 13 Standing seam roof panels 24 12,450 SF' }, modelConfidence: 0.95,
    flags: [], status: 'READY', edits: [], version: 0, ...overrides,
  };
}

export const BLOCKED = item({
  id: 'doc_1-i2', itemRef: 'R-2', description: 'Panel ridge cap', quantity: 3100, unit: 'LF',
  source: { page: 2, quote: 'R-2 07 41 13 Panel ridge cap 24 310 LF' }, status: 'NEEDS_REVIEW',
  flags: [{ code: 'QTY_NOT_IN_SOURCE', blocking: true, message: 'The quote does not contain 3100.' }],
});

export function takeoff(overrides: Partial<Takeoff> = {}): Takeoff {
  return {
    documentId: 'doc_1', filename: DOC.filename, status: 'REVIEW', error: null,
    extraction: {
      provider: 'replay:fixtures', model: 'claude-sonnet-5-5', promptVersion: 'takeoff-extract@1',
      extractedAt: '2026-11-30T20:01:00Z', durationMs: 12, notes: ['Quantities are for bid reference only.'], rejected: [],
    },
    items: [item(), BLOCKED], version: 3, ...overrides,
  };
}

export const HIT: SearchHit = {
  passageId: 'doc_1:1:0', documentId: 'doc_1', filename: DOC.filename, page: 1, section: '07 41 13',
  heading: '1.4 WARRANTY. Manufacturer\'s 20 year finish warranty.', text: DOC.pages[0].text, start: 0, end: 52,
  score: 0.0328, matched: ['finish', 'warranty'], retrieval: { keywordRank: 1, vectorRank: 2, similarity: 0.612 },
};

export const ANSWER: Answer = {
  question: 'How long is the finish warranty?', status: 'ANSWERED', answer: 'The finish warranty is 20 years.',
  citations: [{ passageId: HIT.passageId, documentId: 'doc_1', filename: DOC.filename, page: 1, section: '07 41 13', heading: HIT.heading, quote: "Manufacturer's 20 year finish warranty", verified: true }],
  problems: [], hits: [HIT], searchMode: 'HYBRID', provider: 'replay:fixtures', model: 'claude-sonnet-5-5', promptVersion: 'spec-answer@1',
};

export function job(overrides: Partial<SyncJob> = {}): SyncJob {
  return {
    documentId: 'doc_1', projectName: 'spec-07-41-13-roof-panels', approvedBy: 'estimator', status: 'ACCEPTED',
    lineCount: 4, attempts: 2, nextAttemptAt: null, estimateId: 'EST-00001', lastError: null, idempotencyKey: 'takeoff-doc_1',
    history: [
      { at: '2026-12-01T10:00:00Z', event: 'Queued 4 line(s), approved by estimator' },
      { at: '2026-12-01T10:00:01Z', event: 'Attempt 1: HTTP 503; retrying in 278 ms' },
      { at: '2026-12-01T10:00:02Z', event: 'Attempt 2: accepted as EST-00001; waiting for the posted webhook' },
    ],
    ...overrides,
  };
}
