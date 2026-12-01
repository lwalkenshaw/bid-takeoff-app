import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DocumentService, DocumentSummary, problemDetail } from './document.service';

/** Upload a bid PDF, watch it being read, and open it for review. */
@Component({
  selector: 'app-documents',
  imports: [DatePipe, RouterLink],
  templateUrl: './documents.html',
  styleUrl: './documents.css',
})
export class Documents implements OnInit {
  private readonly api = inject(DocumentService);
  private timer?: ReturnType<typeof setTimeout>;

  protected readonly documents = signal<DocumentSummary[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly uploading = signal(false);
  protected readonly pill = { READY: 'pill-ok', INGESTING: 'pill-warn', FAILED: 'pill-block' } as const;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  ngOnInit(): void {
    this.refresh();
  }

  /** Reloads the list, and keeps reloading while any document is still being read. */
  protected refresh(): void {
    clearTimeout(this.timer);
    this.api.list().subscribe({
      next: (documents) => {
        this.documents.set(documents);
        if (documents.some((d) => d.status === 'INGESTING')) {
          this.timer = setTimeout(() => this.refresh(), 1500);
        }
      },
      error: (e) => this.error.set(problemDetail(e)),
    });
  }

  protected onFile(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = ''; // so choosing the same file again fires a change event
    if (!file) {
      return;
    }
    this.error.set(null);
    this.uploading.set(true);
    this.api.upload(file).subscribe({
      next: () => {
        this.uploading.set(false);
        this.refresh();
      },
      error: (e) => {
        this.uploading.set(false);
        this.error.set(problemDetail(e));
      },
    });
  }
}
