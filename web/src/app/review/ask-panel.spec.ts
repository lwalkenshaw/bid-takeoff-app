import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { SearchService } from './api';
import { AskPanel } from './ask-panel';
import { Highlight } from './highlight';
import { ANSWER, DOC, HIT } from './testing';

describe('AskPanel', () => {
  let api: { ask: ReturnType<typeof vi.fn>; search: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    api = { ask: vi.fn(() => of(ANSWER)), search: vi.fn(() => of({ mode: 'HYBRID', fallbackReason: null, hits: [HIT] })) };
    TestBed.configureTestingModule({ providers: [{ provide: SearchService, useValue: api }] });
  });

  async function render() {
    const fixture = TestBed.createComponent(AskPanel);
    fixture.componentRef.setInput('documentId', 'doc_1');
    fixture.componentRef.setInput('filename', DOC.filename);
    const shown: Highlight[] = [];
    fixture.componentInstance.show.subscribe((h) => shown.push(h));
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const click = async (selector: string) => {
      (el.querySelector(selector) as HTMLElement).click();
      await fixture.whenStable();
    };
    return { fixture, el, click, shown };
  }

  it('offers the recorded questions for the sample document and asks one when chosen', async () => {
    const { el, click } = await render();
    expect(el.querySelectorAll('.samples .tab').length).toBe(5);

    await click('.samples .tab');

    expect(api.ask).toHaveBeenCalledWith('How long is the finish warranty?', 'doc_1');
    expect(el.querySelector('.answer .text')?.textContent).toBe('The finish warranty is 20 years.');
    expect(el.querySelector('.answer .pill-ok')?.textContent).toContain('every quote found');
  });

  it('shows a citation on the page when it is clicked', async () => {
    const { click, shown } = await render();
    await click('.samples .tab');
    await click('.citation');
    expect(shown).toEqual([{ page: 1, quote: "Manufacturer's 20 year finish warranty", label: 'Quoted in the answer' }]);
  });

  it('lists the passages with how each was found, and shows one at its exact place', async () => {
    const { el, click, shown } = await render();
    await click('.samples .tab');
    expect(el.querySelector('.hit')?.textContent).toContain('keyword #1 · meaning #2 (0.61)');
    expect(el.querySelector('.hit')?.textContent).toContain('matched: finish, warranty');

    await click('.hit');
    expect(shown[0]).toEqual({ page: 1, start: 0, end: 52, label: `Passage: ${HIT.heading}` });
  });

  it('says so plainly when the document does not answer the question', async () => {
    api.ask.mockReturnValue(of({ ...ANSWER, status: 'NOT_IN_DOCUMENTS', answer: null, citations: [] }));
    const { el, click } = await render();
    await click('.samples .tab');
    expect(el.querySelector('.answer')?.textContent).toContain('Not in the document');
    expect(el.querySelector('.answer .text')).toBeNull();
  });

  it('shows an unverified answer with the reason it failed the checks', async () => {
    api.ask.mockReturnValue(of({ ...ANSWER, status: 'UNVERIFIED', answer: 'The finish warranty is 25 years.',
      problems: ['Number(s) in the answer not found in a verified quote: 25'] }));
    const { el, click } = await render();
    await click('.samples .tab');
    expect(el.querySelector('.answer .pill-block')?.textContent).toContain('Not verified');
    expect(el.querySelector('.answer .error')?.textContent).toContain('not found in a verified quote: 25');
  });

  it('shows the server reason when a question has no recorded answer', async () => {
    api.ask.mockReturnValue(throwError(() => ({ status: 503, error: { detail: 'No recorded answer for this question. Set LLM_MODE=live.' } })));
    const { el, click } = await render();
    await click('.samples .tab');
    expect(el.querySelector('[role=alert]')?.textContent).toContain('LLM_MODE=live');
  });

  it('searches without asking the model, and explains a keyword-only fallback', async () => {
    api.search.mockReturnValue(of({ mode: 'KEYWORD', fallbackReason: 'Search by meaning is unavailable. Showing keyword matches only.', hits: [HIT] }));
    const { fixture, el } = await render();
    const input = el.querySelector('input[name=q]') as HTMLInputElement;
    input.value = 'ridge cap';
    input.dispatchEvent(new Event('input'));
    await fixture.whenStable();
    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Search only') as HTMLElement).click();
    await fixture.whenStable();

    expect(api.search).toHaveBeenCalledWith('ridge cap', 'doc_1');
    expect(api.ask).not.toHaveBeenCalled();
    expect(el.querySelector('.notice')?.textContent).toContain('keyword matches only');
    expect(el.querySelector('.answer')).toBeNull();
  });
});
