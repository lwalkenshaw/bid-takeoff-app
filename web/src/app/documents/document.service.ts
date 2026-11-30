import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export type DocumentStatus = 'INGESTING' | 'READY' | 'FAILED';

export interface DocumentSummary {
  id: string;
  filename: string;
  uploadedAt: string;
  uploadedBy: string;
  status: DocumentStatus;
  error: string | null;
  pageCount: number;
}

export interface PageText {
  page: number;
  text: string;
  method: 'TEXT' | 'OCR';
  ocrConfidence: number | null;
  rawOcrConfidence: number | null;
}

export interface DocumentDetail extends Omit<DocumentSummary, 'pageCount'> {
  sha256: string;
  pages: PageText[];
}

@Injectable({ providedIn: 'root' })
export class DocumentService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/ingestion/documents';

  list(): Observable<DocumentSummary[]> {
    return this.http.get<DocumentSummary[]>(this.base);
  }

  get(id: string): Observable<DocumentDetail> {
    return this.http.get<DocumentDetail>(`${this.base}/${id}`);
  }

  upload(file: File): Observable<DocumentSummary> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<DocumentSummary>(this.base, form);
  }
}

/** The server answers errors as problem JSON; "detail" is the sentence meant for a person. */
export function problemDetail(error: unknown): string {
  const body = (error as { error?: { detail?: string } })?.error;
  const status = (error as { status?: number })?.status;
  return body?.detail ?? (status ? `Request failed (HTTP ${status})` : 'No response from the server');
}
