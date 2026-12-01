import { DatePipe } from '@angular/common';
import { Component, DestroyRef, effect, inject, input, signal } from '@angular/core';
import { problemDetail } from '../documents/document.service';
import { SyncJob, SyncService } from './api';

/** Follows an approved takeoff into accounting: attempts, retries, and the webhook that confirms posting. */
@Component({
  selector: 'app-sync-panel',
  imports: [DatePipe],
  templateUrl: './sync-panel.html',
  styleUrl: './sync-panel.css',
})
export class SyncPanel {
  private readonly api = inject(SyncService);
  private timer?: ReturnType<typeof setTimeout>;

  readonly documentId = input.required<string>();

  protected readonly job = signal<SyncJob | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly pill = { PENDING: 'pill-warn', ACCEPTED: 'pill-warn', POSTED: 'pill-ok', FAILED: 'pill-block' } as const;
  protected readonly label = {
    PENDING: 'sending',
    ACCEPTED: 'accepted, waiting for confirmation',
    POSTED: 'posted in accounting',
    FAILED: 'failed',
  } as const;

  constructor() {
    effect(() => this.load(this.documentId()));
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  /** Reloads while the job is still moving. The approval reaches this service by message, so at first there may be no job yet. */
  private load(documentId: string): void {
    clearTimeout(this.timer);
    this.api.get(documentId).subscribe({
      next: (job) => {
        this.job.set(job);
        this.error.set(null);
        if (job.status === 'PENDING' || job.status === 'ACCEPTED') this.again(documentId);
      },
      error: (e) => {
        if (e?.status === 404) this.again(documentId);
        else this.error.set(problemDetail(e));
      },
    });
  }

  private again(documentId: string): void {
    this.timer = setTimeout(() => this.load(documentId), 1500);
  }

  protected retry(): void {
    this.api.retry(this.documentId()).subscribe({
      next: (job) => {
        this.job.set(job);
        this.again(this.documentId());
      },
      error: (e) => this.error.set(problemDetail(e)),
    });
  }
}
