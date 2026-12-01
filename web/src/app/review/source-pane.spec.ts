import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Highlight } from './highlight';
import { SourcePane } from './source-pane';
import { DOC } from './testing';

describe('SourcePane', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] }));

  async function render(page = 1, highlight: Highlight | null = null) {
    const fixture = TestBed.createComponent(SourcePane);
    fixture.componentRef.setInput('document', DOC);
    fixture.componentRef.setInput('page', page);
    fixture.componentRef.setInput('highlight', highlight);
    await fixture.whenStable();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows the page text exactly as it was read, and how it was read', async () => {
    const { el } = await render(2);
    expect(el.querySelector('.page-text')?.textContent).toBe(DOC.pages[1].text);
    expect(el.querySelector('.how')?.textContent).toContain('75% after cleaning the image, 66.1% before');
  });

  it('marks a quote on its page despite different spacing', async () => {
    const { el } = await render(2, { page: 2, quote: 'R-2 07 41 13 Panel ridge cap 24 310 LF', label: 'Source of R-2' });
    expect(el.querySelector('mark')?.textContent).toBe('R-2   07 41 13   Panel ridge cap   24   310   LF');
    expect(el.querySelector('.where')?.textContent).toContain('Source of R-2');
    // The text around the mark is untouched.
    expect(el.querySelector('.page-text')?.textContent).toBe(DOC.pages[1].text);
  });

  it('says so when the quote is not on the page at all', async () => {
    const { el } = await render(2, { page: 2, quote: 'Box gutters 6 in. with downspouts', label: 'Source of the gutter' });
    expect(el.querySelector('mark')).toBeNull();
    expect(el.querySelector('.where.missing')?.textContent).toContain('this text is not on the page');
  });

  it('marks nothing on other pages', async () => {
    const { el } = await render(1, { page: 2, quote: 'Panel ridge cap', label: 'Source of R-2' });
    expect(el.querySelector('mark')).toBeNull();
    expect(el.querySelector('.where')).toBeNull();
  });

  it('changes page from the tabs', async () => {
    const { fixture, el } = await render(1);
    const pages: number[] = [];
    fixture.componentInstance.page.subscribe((p) => pages.push(p));
    (el.querySelectorAll('[role=tab]')[1] as HTMLElement).click();
    await fixture.whenStable();
    expect(pages).toEqual([2]);
    expect(el.querySelector('.page-text')?.textContent).toContain('R-1');
  });

  it('fetches the page image with the app\'s HTTP client, so the token goes with it', async () => {
    const createObjectURL = vi.fn(() => 'blob:page-2');
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL, revokeObjectURL: vi.fn() }));
    const { fixture, el } = await render(2);
    ([...el.querySelectorAll('.tab')].find((b) => b.textContent?.trim() === 'Page image') as HTMLElement).click();
    await fixture.whenStable();

    const request = TestBed.inject(HttpTestingController).expectOne('/api/ingestion/documents/doc_1/pages/2/image');
    expect(request.request.responseType).toBe('blob');
    request.flush(new Blob(['png']));
    await fixture.whenStable();

    expect(el.querySelector('img.page-image')?.getAttribute('src')).toBe('blob:page-2');
    vi.unstubAllGlobals();
  });
});
