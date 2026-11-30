import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of } from 'rxjs';

export const SERVICES = [
  { key: 'ingestion', label: 'Ingestion', does: 'Reads uploaded PDFs, with OCR for scans' },
  { key: 'extraction', label: 'Extraction', does: 'Proposes line items and checks them against the page' },
  { key: 'search', label: 'Search', does: 'Hybrid search and grounded answers' },
  { key: 'sync', label: 'Sync', does: 'Posts approved takeoffs to accounting' },
] as const;

export type ServiceKey = (typeof SERVICES)[number]['key'];

export interface ServiceStatus {
  key: ServiceKey;
  state: 'up' | 'forbidden' | 'down';
  detail: string;
}

interface PingResponse {
  service: string;
  user: string;
  roles: string[];
}

/** Calls each service's ping through the gateway, so "up" means the whole path works. */
@Injectable({ providedIn: 'root' })
export class StatusService {
  private readonly http = inject(HttpClient);

  ping(key: ServiceKey): Observable<ServiceStatus> {
    return this.http.get<PingResponse>(`/api/${key}/ping`).pipe(
      map((body): ServiceStatus => ({ key, state: 'up', detail: `${body.service} answered ${body.user}` })),
      catchError((error: HttpErrorResponse) =>
        of<ServiceStatus>(
          error.status === 403
            ? { key, state: 'forbidden', detail: 'Reached, but your account lacks the estimator role' }
            : { key, state: 'down', detail: error.status ? `HTTP ${error.status}` : 'No response from the gateway' },
        ),
      ),
    );
  }
}
