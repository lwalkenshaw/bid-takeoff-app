import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { SyncService } from './api';
import { SyncPanel } from './sync-panel';
import { job } from './testing';

describe('SyncPanel', () => {
  let api: { get: ReturnType<typeof vi.fn>; retry: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    vi.useFakeTimers();
    api = { get: vi.fn(() => of(job({ status: 'POSTED' }))), retry: vi.fn(() => of(job({ status: 'PENDING', attempts: 0 }))) };
    TestBed.configureTestingModule({ providers: [{ provide: SyncService, useValue: api }] });
  });
  afterEach(() => vi.useRealTimers());

  async function render() {
    const fixture = TestBed.createComponent(SyncPanel);
    fixture.componentRef.setInput('documentId', 'doc_1');
    fixture.detectChanges();
    await Promise.resolve();
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('shows the estimate, the attempts and the history once posted, and stops polling', async () => {
    const { el } = await render();
    expect(el.querySelector('.pill-ok')?.textContent).toContain('posted in accounting');
    expect(el.textContent).toContain('EST-00001');
    expect(el.querySelectorAll('.history li').length).toBe(3);
    expect(el.textContent).toContain('takeoff-doc_1');

    vi.advanceTimersByTime(10_000);
    expect(api.get).toHaveBeenCalledTimes(1);
  });

  it('keeps polling while the job is waiting for the webhook', async () => {
    api.get.mockReturnValueOnce(of(job({ status: 'ACCEPTED' })));
    const { fixture, el } = await render();
    expect(el.querySelector('.pill-warn')?.textContent).toContain('waiting for confirmation');

    vi.advanceTimersByTime(1500);
    fixture.detectChanges();
    expect(api.get).toHaveBeenCalledTimes(2);
    expect(el.querySelector('.pill-ok')).toBeTruthy();
  });

  it('waits when the approval has not reached the sync service yet', async () => {
    api.get.mockReturnValueOnce(throwError(() => ({ status: 404 })));
    const { fixture, el } = await render();
    expect(el.textContent).toContain('Queued for posting');
    expect(el.querySelector('[role=alert]')).toBeNull();

    vi.advanceTimersByTime(1500);
    fixture.detectChanges();
    expect(el.textContent).toContain('EST-00001');
  });

  it('offers a retry when the job failed, and shows why it failed', async () => {
    api.get.mockReturnValue(of(job({ status: 'FAILED', estimateId: null, lastError: 'Gave up after 8 attempts. Last error: HTTP 503' })));
    const { fixture, el } = await render();
    expect(el.querySelector('.error')?.textContent).toContain('Gave up after 8 attempts');

    (el.querySelector('.title .btn') as HTMLElement).click();
    fixture.detectChanges();
    expect(api.retry).toHaveBeenCalledWith('doc_1');
    expect(el.querySelector('.pill-warn')?.textContent).toContain('sending');
  });
});
