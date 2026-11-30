import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { DocumentDetail, DocumentService, DocumentSummary, problemDetail } from './document.service';
import { Documents } from './documents';

const roof: DocumentSummary = {
  id: 'doc_1', filename: 'roof.pdf', uploadedAt: '2026-11-30T20:00:00Z', uploadedBy: 'estimator',
  status: 'READY', error: null, pageCount: 2,
};
const scanDetail: DocumentDetail = {
  id: 'doc_1', filename: 'roof.pdf', sha256: 'abc', uploadedAt: roof.uploadedAt, uploadedBy: 'estimator',
  status: 'READY', error: null,
  pages: [
    { page: 1, text: 'SECTION 07 41 13', method: 'TEXT', ocrConfidence: null, rawOcrConfidence: null },
    { page: 2, text: 'Ww-1 8.200 SF', method: 'OCR', ocrConfidence: 75, rawOcrConfidence: 66.1 },
  ],
};

describe('Documents', () => {
  let api: { list: ReturnType<typeof vi.fn>; get: ReturnType<typeof vi.fn>; upload: ReturnType<typeof vi.fn> };

  beforeEach(async () => {
    api = { list: vi.fn(() => of([roof])), get: vi.fn(() => of(scanDetail)), upload: vi.fn(() => of(roof)) };
    await TestBed.configureTestingModule({
      imports: [Documents],
      providers: [{ provide: DocumentService, useValue: api }],
    }).compileComponents();
  });

  async function render() {
    const fixture = TestBed.createComponent(Documents);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('lists uploaded documents with their status', async () => {
    const { el } = await render();
    const row = el.querySelector('tbody tr')!;
    expect(row.textContent).toContain('roof.pdf');
    expect(row.querySelector('.pill-ready')).toBeTruthy();
  });

  it('says what to do when nothing has been uploaded', async () => {
    api.list.mockReturnValue(of([]));
    expect((await render()).el.textContent).toContain('Nothing uploaded yet');
  });

  it('opens a document and shows how each page was read', async () => {
    const { fixture, el } = await render();
    (el.querySelector('tbody tr') as HTMLElement).click();
    await fixture.whenStable();
    expect(el.querySelector('.page-text')?.textContent).toBe('SECTION 07 41 13');

    (el.querySelectorAll('.tab')[1] as HTMLElement).click();
    await fixture.whenStable();
    expect(el.querySelector('.page-text')?.textContent).toBe('Ww-1 8.200 SF');
    expect(el.textContent).toContain('75% after cleaning the image, 66.1% before');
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
