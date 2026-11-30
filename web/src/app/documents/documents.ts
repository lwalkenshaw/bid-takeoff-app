import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { DocumentDetail, DocumentService, DocumentSummary, problemDetail } from './document.service';

/** Upload a bid PDF, watch it being read, and look at the text each page gave. */
@Component({
  selector: 'app-documents',
  imports: [DatePipe],
  templateUrl: './documents.html',
  styleUrl: './documents.css',
})
export class Documents implements OnInit {
  private readonly api = inject(DocumentService);
  private timer?: ReturnType<typeof setTimeout>;

  protected readonly documents = signal<DocumentSummary[]>([]);
  protected readonly selected = signal<DocumentDetail | null>(null);
  protected readonly page = signal(1);
  protected readonly error = signal<string | null>(null);
  protected readonly uploading = signal(false);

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

  protected open(document: DocumentSummary): void {
    this.error.set(null);
    this.api.get(document.id).subscribe({
      next: (detail) => {
        this.selected.set(detail);
        this.page.set(1);
      },
      error: (e) => this.error.set(problemDetail(e)),
    });
  }

  protected currentPage() {
    return this.selected()?.pages.find((p) => p.page === this.page()) ?? null;
  }
}
