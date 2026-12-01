import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { DocumentService, DocumentSummary, problemDetail } from './document.service';
import { Documents } from './documents';

const roof: DocumentSummary = {
  id: 'doc_1', filename: 'roof.pdf', uploadedAt: '2026-11-30T20:00:00Z', uploadedBy: 'estimator',
  status: 'READY', error: null, pageCount: 2,
};

describe('Documents', () => {
  let api: { list: ReturnType<typeof vi.fn>; upload: ReturnType<typeof vi.fn> };

  beforeEach(async () => {
    api = { list: vi.fn(() => of([roof])), upload: vi.fn(() => of(roof)) };
    await TestBed.configureTestingModule({
      imports: [Documents],
      providers: [provideRouter([]), { provide: DocumentService, useValue: api }],
    }).compileComponents();
  });

  async function render() {
    const fixture = TestBed.createComponent(Documents);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('lists uploaded documents with their status and a way into the review', async () => {
    const { el } = await render();
    const row = el.querySelector('tbody tr')!;
    expect(row.textContent).toContain('roof.pdf');
    expect(row.querySelector('.pill-ok')).toBeTruthy();
    expect(row.querySelector('a.btn')?.getAttribute('href')).toBe('/documents/doc_1');
  });

  it('offers no review for a document that is still being read or failed', async () => {
    api.list.mockReturnValue(of([{ ...roof, status: 'FAILED', error: 'pdfinfo failed' }]));
    const { el } = await render();
    expect(el.querySelector('tbody a')).toBeNull();
    expect(el.querySelector('.pill-block')).toBeTruthy();
    expect(el.textContent).toContain('pdfinfo failed');
  });

  it('says what to do when nothing has been uploaded', async () => {
    api.list.mockReturnValue(of([]));
    expect((await render()).el.textContent).toContain('Nothing uploaded yet');
  });

  it('uploads the chosen file and reloads the list', async () => {
    const { fixture, el } = await render();
    const input = el.querySelector('input[type=file]') as HTMLInputElement;
    const file = new File(['%PDF-1.7'], 'wall.pdf', { type: 'application/pdf' });
    Object.defineProperty(input, 'files', { value: [file], configurable: true });
    input.dispatchEvent(new Event('change'));
    await fixture.whenStable();

    expect(api.upload).toHaveBeenCalledWith(file);
    expect(api.list).toHaveBeenCalledTimes(2);
  });

  it('shows the server reason when an upload is refused', async () => {
    api.upload.mockReturnValue(throwError(() => ({ status: 400, error: { detail: 'Only PDF files are supported' } })));
    const { fixture, el } = await render();
    const input = el.querySelector('input[type=file]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['zip'], 'x.pdf')], configurable: true });
    input.dispatchEvent(new Event('change'));
    await fixture.whenStable();

    expect(el.querySelector('[role=alert]')?.textContent).toContain('Only PDF files are supported');
  });
});

describe('problemDetail', () => {
  it('prefers the server sentence, then the status, then a plain fallback', () => {
    expect(problemDetail({ status: 404, error: { detail: 'Document doc_x not found' } })).toBe('Document doc_x not found');
    expect(problemDetail({ status: 503 })).toBe('Request failed (HTTP 503)');
    expect(problemDetail({})).toBe('No response from the server');
  });
});
