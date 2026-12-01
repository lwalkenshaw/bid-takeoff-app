import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { DocumentService } from '../documents/document.service';
import { SearchService, SyncService, TakeoffService } from './api';
import { Review } from './review';
import { BLOCKED, DOC, item, job, takeoff } from './testing';

describe('Review', () => {
  let takeoffs: Record<'get' | 'updateItem' | 'approveItem' | 'rejectItem' | 'approve' | 'reextract', ReturnType<typeof vi.fn>>;

  beforeEach(() => {
    takeoffs = {
      get: vi.fn(() => of(takeoff())),
      updateItem: vi.fn(() => of(takeoff())),
      approveItem: vi.fn(() => of(takeoff({ items: [item({ status: 'APPROVED' }), BLOCKED] }))),
      rejectItem: vi.fn(() => of(takeoff({ items: [item({ status: 'APPROVED' }), { ...BLOCKED, status: 'REJECTED' }] }))),
      approve: vi.fn(() => of(takeoff({ status: 'APPROVED', items: [item({ status: 'APPROVED' }), { ...BLOCKED, status: 'REJECTED' }] }))),
      reextract: vi.fn(() => of(takeoff({ status: 'EXTRACTING', items: [] }))),
    };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: DocumentService, useValue: { get: vi.fn(() => of(DOC)) } },
        { provide: TakeoffService, useValue: takeoffs },
        { provide: SearchService, useValue: { ask: vi.fn(), search: vi.fn() } },
        { provide: SyncService, useValue: { get: vi.fn(() => of(job({ status: 'POSTED' }))), retry: vi.fn() } },
      ],
    });
  });

  async function render() {
    const fixture = TestBed.createComponent(Review);
    fixture.componentRef.setInput('id', 'doc_1');
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const button = (label: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === label) as HTMLButtonElement;
    const click = async (target: HTMLElement) => {
      target.click();
      await fixture.whenStable();
    };
    return { fixture, el, button, click, rows: () => [...el.querySelectorAll('.items tbody tr')] as HTMLElement[] };
  }

  it('lists the items with their checks and counts what is left to decide', async () => {
    const { el, rows } = await render();
    expect(rows().length).toBe(2);
    expect(rows()[0].textContent).toContain('12,450');
    expect(rows()[0].querySelector('.pill-ok')?.textContent).toContain('grounded');
    expect(rows()[1].querySelector('.pill-block')?.textContent).toContain('qty not in source');
    expect(el.querySelector('.summary')?.textContent).toContain('2 items: 2 to decide');
    expect(el.querySelector('.summary .blocked')?.textContent).toContain('1 blocked');
  });

  it('selecting an item turns to its page and marks its quote in the source', async () => {
    const { el, rows, click } = await render();
    expect(el.querySelector('.page-text')?.textContent).toContain('WARRANTY'); // page 1

    await click(rows()[1]);

    expect(el.querySelector('mark')?.textContent).toBe('R-2   07 41 13   Panel ridge cap   24   310   LF');
    expect(el.querySelector('app-item-editor .quote')?.textContent).toContain('Panel ridge cap');
    expect(rows()[1].classList).toContain('selected');
  });

  it('approving an item moves on to the next one that needs a decision', async () => {
    const { el, rows, click, button } = await render();
    await click(rows()[0]);
    await click(button('Approve'));

    expect(takeoffs.approveItem).toHaveBeenCalledWith('doc_1', expect.objectContaining({ id: 'doc_1-i1', version: 0 }), undefined);
    expect(rows()[0].querySelector('.pill-ok')).toBeTruthy();
    expect(rows()[1].classList).toContain('selected');
    expect(el.querySelector('app-item-editor .title')?.textContent).toContain('R-2');
  });

  it('only lets the takeoff be approved when every item is decided, then follows it into accounting', async () => {
    const { el, rows, click, button } = await render();
    expect(button('Approve takeoff and send to accounting').disabled).toBe(true);

    await click(rows()[0]);
    await click(button('Approve'));
    await click(button('Reject'));
    expect(button('Approve takeoff and send to accounting').disabled).toBe(false);

    await click(button('Approve takeoff and send to accounting'));
    expect(takeoffs.approve).toHaveBeenCalledWith('doc_1', 3);
    expect(el.textContent).toContain('The takeoff is locked');
    expect(el.querySelector('app-sync-panel')?.textContent).toContain('posted in accounting');
    expect(button('Extract again')).toBeUndefined();
  });

  it('shows the server reason when a change is refused, and keeps what is on screen', async () => {
    takeoffs.approveItem.mockReturnValue(throwError(() => ({ status: 400, error: { detail: 'Item has unresolved issues (QTY_NOT_IN_SOURCE).' } })));
    const { el, rows, click, button } = await render();
    await click(rows()[0]);
    await click(button('Approve'));
    expect(el.querySelector('[role=alert]')?.textContent).toContain('unresolved issues');
    expect(rows().length).toBe(2);
  });

  it('reloads when someone else changed the takeoff first, and says why nothing was saved', async () => {
    takeoffs.approveItem.mockReturnValue(throwError(() => ({ status: 409, error: { detail: 'This takeoff was changed by someone else since you loaded it.' } })));
    const { el, rows, click, button } = await render();
    takeoffs.get.mockReturnValue(of(takeoff({ items: [item({ quantity: 12000, version: 1 }), BLOCKED] })));
    await click(rows()[0]);
    await click(button('Approve'));

    expect(el.querySelector('[role=alert]')?.textContent).toContain('changed by someone else');
    expect(takeoffs.get).toHaveBeenCalledTimes(2);
    expect(rows()[0].textContent).toContain('12,000');
  });

  it('waits when extraction has not picked the document up yet', async () => {
    vi.useFakeTimers();
    takeoffs.get.mockReturnValueOnce(throwError(() => ({ status: 404 })));
    const fixture = TestBed.createComponent(Review);
    fixture.componentRef.setInput('id', 'doc_1');
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Waiting for extraction');

    vi.advanceTimersByTime(1500);
    fixture.detectChanges();
    expect(el.querySelectorAll('.items tbody tr').length).toBe(2);
    vi.useRealTimers();
  });

  it('shows why extraction failed and offers to run it again', async () => {
    takeoffs.get.mockReturnValue(of(takeoff({ status: 'FAILED', error: 'No recorded model response for this document', items: [], extraction: null })));
    const { el, button, click } = await render();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('No recorded model response');

    takeoffs.get.mockReturnValue(of(takeoff()));
    await click(button('Extract again'));
    expect(takeoffs.reextract).toHaveBeenCalledWith('doc_1');
  });

  it('shows what the model noted and which run produced the items', async () => {
    const { el } = await render();
    expect(el.querySelector('.notes')?.textContent).toContain('bid reference only');
    expect(el.textContent).toContain('replay:fixtures · claude-sonnet-5-5 · takeoff-extract@1');
  });
});
